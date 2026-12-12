package com.example.intelligentfileorganizer.data.repository

import android.net.Uri
import android.util.Log
import com.example.intelligentfileorganizer.data.local.dao.StorageConfigDao
import com.example.intelligentfileorganizer.data.local.dao.FileDao
import com.example.intelligentfileorganizer.data.local.dao.FolderDao
import com.example.intelligentfileorganizer.data.local.dao.OrganizationActivityDao
import com.example.intelligentfileorganizer.data.local.entity.FileEntity
import com.example.intelligentfileorganizer.data.local.entity.FolderEntity
import com.example.intelligentfileorganizer.domain.analysis.AnalysisRepository
import com.example.intelligentfileorganizer.domain.model.FileItem
import com.example.intelligentfileorganizer.domain.model.FolderDeletionOutcome
import com.example.intelligentfileorganizer.storage.SafFolderSummary
import com.example.intelligentfileorganizer.storage.FileMoveStorage
import com.example.intelligentfileorganizer.storage.IncomingMetadata
import com.example.intelligentfileorganizer.storage.SafStorageManager
import com.example.intelligentfileorganizer.util.AppResult
import com.example.intelligentfileorganizer.util.FileNameUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

import java.io.File
import java.util.concurrent.TimeUnit

class FileRepository(
    private val fileDao: FileDao,
    private val folderDao: FolderDao,
    private val safStorageManager: SafStorageManager,
    private val analysisRepository: AnalysisRepository,
    private val fileMoveStorage: FileMoveStorage = safStorageManager,
    private val organizationActivityDao: OrganizationActivityDao? = null,
    private val storageConfigDao: StorageConfigDao? = null,
    private val recycleBinDir: File? = null,
    private val recycledFolderStore: RecycledFolderStore? = null
) {

    fun observeRecentFiles(limit: Int = 10): Flow<List<FileItem>> {
        return fileDao.observeRecentFiles(limit).map { list ->
            list.map { entity ->
                val folderName = folderDao.getFolderById(entity.folderId)?.name ?: "Root"
                entity.toDomain(folderPath = folderName)
            }
        }
    }

    fun observeFilesByFolder(folderId: Long): Flow<List<FileItem>> {
        return fileDao.observeFilesByFolder(folderId).map { list ->
            val folderName = folderDao.getFolderById(folderId)?.name ?: ""
            list.map { it.toDomain(folderPath = folderName) }
        }
    }

    suspend fun getFileById(id: Long): FileItem? {
        val entity = fileDao.getFileById(id) ?: return null
        val folderName = folderDao.getFolderById(entity.folderId)?.name ?: ""
        return entity.toDomain(folderPath = folderName)
    }

    suspend fun getFileBySourceKey(sourceKey: String): FileItem? {
        val entity = fileDao.getFileBySourceKey(sourceKey) ?: return null
        val folderName = folderDao.getFolderById(entity.folderId)?.name.orEmpty()
        return entity.toDomain(folderPath = folderName)
    }

    suspend fun getAllFiles(): List<FileItem> {
        val folderNames = folderDao.getAllFolders().associate { it.id to it.name }
        return fileDao.getAllFiles().map { entity ->
            val folderName = folderNames[entity.folderId].orEmpty()
            entity.toDomain(folderPath = folderName)
        }
    }

    /**
     * Executes the safe 2-phase save workflow:
     * 1. Validate destination folder exists in DB and SAF
     * 2. Stream-copy file into SAF destination with duplicate collision protection
     * 3. Insert metadata into Room
     * 4. If Room insert fails, delete copied SAF document to prevent orphaned files
     */
    suspend fun saveIncomingFile(
        metadata: IncomingMetadata,
        desiredFileName: String,
        targetFolderId: Long,
        sourceKey: String? = null,
        originalSourceUri: String? = null
    ): AppResult<FileItem> {
        val folderEntity = folderDao.getFolderById(targetFolderId)
            ?: return AppResult.Error("Selected folder could not be found.")
        if (sourceKey != null) {
            val existing = fileDao.getFileBySourceKey(sourceKey)
            if (existing != null) return AppResult.Success(existing.toDomain(folderEntity.name))
        }

        val sanitizedDesiredName = FileNameUtils.sanitizeFileName(desiredFileName, fallback = metadata.displayName)
        val finalWithExtension = FileNameUtils.ensureExtension(sanitizedDesiredName, metadata.extension)

        // 1. Stream copy into SAF destination folder
        val saveDocResult = safStorageManager.saveFileToFolder(
            sourceUri = metadata.uri,
            destinationFolderUri = Uri.parse(folderEntity.documentUri),
            desiredFileName = finalWithExtension,
            mimeType = metadata.mimeType
        )

        if (saveDocResult is AppResult.Error) {
            return AppResult.Error(saveDocResult.message, saveDocResult.cause)
        }

        val savedDoc = (saveDocResult as AppResult.Success).data

        // 2. Insert into Room database
        val entity = FileEntity(
            originalName = metadata.displayName,
            storedName = savedDoc.storedName,
            mimeType = metadata.mimeType,
            extension = FileNameUtils.extractExtension(savedDoc.storedName),
            sizeBytes = savedDoc.sizeBytes,
            documentUri = savedDoc.documentUri.toString(),
            documentId = savedDoc.documentId,
            folderId = targetFolderId,
            importedAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
            sourceKey = sourceKey,
            originalSourceUri = originalSourceUri ?: metadata.uri.toString()
        )

        val insertedId = try {
            fileDao.insertFile(entity)
        } catch (e: Exception) {
            // Rollback: delete copied SAF document if database insertion fails
            safStorageManager.deleteDocument(savedDoc.documentUri)
            return AppResult.Error("Failed to record file metadata in database. File save was rolled back.", e)
        }

        return AppResult.Success(
            entity.copy(id = insertedId).toDomain(folderPath = folderEntity.name)
        )
    }

    suspend fun renameFile(fileId: Long, newName: String): AppResult<FileItem> {
        val entity = fileDao.getFileById(fileId)
            ?: return AppResult.Error("File record not found.")

        val sanitized = FileNameUtils.sanitizeFileName(newName, fallback = entity.storedName)
        val newFullName = FileNameUtils.ensureExtension(sanitized, entity.extension)

        val folderName = folderDao.getFolderById(entity.folderId)?.name.orEmpty()

        if (newFullName == entity.storedName) {
            return AppResult.Success(entity.toDomain(folderPath = folderName))
        }

        // Rename in SAF
        val renameResult = safStorageManager.renameDocument(Uri.parse(entity.documentUri), newFullName)
        if (renameResult is AppResult.Error) {
            return AppResult.Error(renameResult.message, renameResult.cause)
        }

        val updatedUri = (renameResult as AppResult.Success).data
        val updatedEntity = entity.copy(
            storedName = newFullName,
            documentUri = updatedUri.toString(),
            updatedAt = System.currentTimeMillis()
        )
        fileDao.updateFile(updatedEntity)

        return AppResult.Success(updatedEntity.toDomain(folderPath = folderName))
    }

    suspend fun moveFileToFolder(fileId: Long, targetFolderId: Long): AppResult<FileItem> =
        withContext(NonCancellable) {
            moveFileToFolderWithoutCancellation(fileId, targetFolderId)
        }

    private suspend fun moveFileToFolderWithoutCancellation(
        fileId: Long,
        targetFolderId: Long
    ): AppResult<FileItem> {
        val source = fileDao.getFileById(fileId)
            ?: return AppResult.Error("The file could not be found.")
        val destinationFolder = folderDao.getFolderById(targetFolderId)
            ?: return AppResult.Error("The destination folder could not be found.")
        if (source.folderId == targetFolderId) {
            return AppResult.Success(source.toDomain(destinationFolder.name))
        }

        val sourceUri = Uri.parse(source.documentUri)
        val copyResult = fileMoveStorage.saveFileToFolder(
            sourceUri = sourceUri,
            destinationFolderUri = Uri.parse(destinationFolder.documentUri),
            desiredFileName = source.storedName,
            mimeType = source.mimeType
        )
        if (copyResult is AppResult.Error) {
            return AppResult.Error("The file was not moved: ${copyResult.message}", copyResult.cause)
        }
        val copiedDocument = (copyResult as AppResult.Success).data
        val updated = source.copy(
            storedName = copiedDocument.storedName,
            sizeBytes = copiedDocument.sizeBytes,
            documentUri = copiedDocument.documentUri.toString(),
            documentId = copiedDocument.documentId,
            folderId = targetFolderId,
            updatedAt = System.currentTimeMillis()
        )

        try {
            fileDao.updateFile(updated)
        } catch (error: Exception) {
            val cleanupSucceeded = try {
                fileMoveStorage.deleteDocument(copiedDocument.documentUri)
            } catch (cleanupError: Exception) {
                error.addSuppressed(cleanupError)
                false
            }
            if (!cleanupSucceeded) {
                return AppResult.Error(
                    "The file copy was created, but its metadata update and rollback cleanup both failed. " +
                        "Check the destination before retrying.",
                    error
                )
            }
            return AppResult.Error("The file copy was rolled back because its metadata could not be updated.", error)
        }

        val sourceDeleted = try {
            fileMoveStorage.deleteDocument(sourceUri)
        } catch (error: Exception) {
            Log.e(TAG, "Failed to remove the source after copying file $fileId.", error)
            false
        }
        if (!sourceDeleted) {
            val rollbackErrors = mutableListOf<Throwable>()
            var metadataRestored = false
            try {
                fileDao.updateFile(source)
                metadataRestored = true
            } catch (error: Exception) {
                rollbackErrors += error
            }
            if (metadataRestored) {
                try {
                    if (!fileMoveStorage.deleteDocument(copiedDocument.documentUri)) {
                        rollbackErrors += IllegalStateException("The destination copy could not be removed.")
                    }
                } catch (error: Exception) {
                    rollbackErrors += error
                }
            }
            if (rollbackErrors.isNotEmpty()) {
                val failure = IllegalStateException(
                    if (metadataRestored) {
                        "The original file could not be removed and the destination copy could not be removed. " +
                            "Check both folders before retrying."
                    } else {
                        "The original file could not be removed and Room could not be restored. " +
                            "The destination copy was kept to avoid breaking its stored reference; check both folders."
                    }
                )
                rollbackErrors.forEach(failure::addSuppressed)
                return AppResult.Error(failure.message.orEmpty(), failure)
            }
            return AppResult.Error("The original file could not be removed, so the move was canceled.")
        }

        return AppResult.Success(updated.toDomain(destinationFolder.name))
    }

    suspend fun deleteFile(fileId: Long): Boolean {
        val entity = fileDao.getFileById(fileId) ?: return false
        safStorageManager.deleteDocument(Uri.parse(entity.documentUri))
        fileDao.deleteFileById(fileId)
        try {
            analysisRepository.deleteAnalysisForFile(fileId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            Log.e(TAG, "File $fileId was deleted, but its analysis records could not be removed.", e)
        }
        try {
            organizationActivityDao?.markFilesMissing(listOf(fileId))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            Log.e(TAG, "File $fileId was deleted, but its activity history could not be updated.", e)
        }
        return true
    }

    suspend fun deleteFolder(
        folderId: Long,
        expectedSummary: SafFolderSummary
    ): AppResult<FolderDeletionOutcome> = withContext(NonCancellable) {
        deleteFolderWithoutCancellation(folderId, expectedSummary)
    }

    private suspend fun deleteFolderWithoutCancellation(
        folderId: Long,
        expectedSummary: SafFolderSummary
    ): AppResult<FolderDeletionOutcome> {
        val root = folderDao.getFolderById(folderId)
            ?: return AppResult.Error("The selected folder could not be found.")
        val subtreeFolders = getFolderSubtree(root)
        val subtreeIds = subtreeFolders.mapTo(mutableSetOf()) { it.id }
        val subtreeFiles = subtreeIds.flatMap { fileDao.getFilesByFolder(it) }

        val storageResult = safStorageManager.deleteFolderRecursively(
            folderUri = Uri.parse(root.documentUri),
            expectedSummary = expectedSummary
        )
        if (storageResult is AppResult.Error) return storageResult
        val report = (storageResult as AppResult.Success).data
        val metadataPlan = createFolderMetadataDeletionPlan(
            rootFolderId = root.id,
            folders = subtreeFolders,
            files = subtreeFiles,
            storageReport = report
        )
        val deletedFiles = subtreeFiles.filter { it.id in metadataPlan.fileIds }

        if (deletedFiles.isEmpty() && metadataPlan.folderIds.isEmpty()) {
            return AppResult.Error("No folder contents could be deleted. Your stored items were left unchanged.")
        }

        var analysisCleanupFailed = false
        var activityCleanupFailed = false
        try {
            analysisRepository.deleteAnalysisForFiles(metadataPlan.fileIds)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            analysisCleanupFailed = true
            Log.e(TAG, "Analysis cleanup failed after deleting folder contents.", e)
        }

        try {
            deletedFiles.forEach { fileDao.deleteFileById(it.id) }
            metadataPlan.folderRootsToDelete
                .forEach { folderDao.deleteFolderById(it) }
        } catch (e: Exception) {
            Log.e(TAG, "SAF deletion completed partially, but Room metadata cleanup failed.", e)
            return AppResult.Error(
                "Some storage items were deleted, but their local records could not all be updated. Reopen FileLens to retry cleanup.",
                e
            )
        }

        try {
            val deletedFileIds = deletedFiles.map { it.id }
            if (deletedFileIds.isNotEmpty()) organizationActivityDao?.markFilesMissing(deletedFileIds)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            activityCleanupFailed = true
            Log.e(TAG, "Folder deletion succeeded, but related activity history could not be updated.", e)
        }

        try {
            val remainingFolderIds = folderDao.getAllFolders().mapTo(mutableSetOf()) { it.id }
            analysisRepository.deleteRecommendationFeedbackForMissingFolders(remainingFolderIds)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            analysisCleanupFailed = true
            Log.e(TAG, "Folder deletion succeeded, but related recommendation feedback could not be cleaned.", e)
        }

        return AppResult.Success(
            FolderDeletionOutcome(
                deletedFileCount = deletedFiles.size,
                deletedFolderCount = metadataPlan.folderIds.size,
                failedItemCount = report.failedUris.size,
                folderDeleted = report.rootDeleted,
                analysisCleanupFailed = analysisCleanupFailed,
                activityCleanupFailed = activityCleanupFailed
            )
        )
    }

    private suspend fun getFolderSubtree(root: FolderEntity): List<FolderEntity> {
        val folders = mutableListOf(root)
        val seen = mutableSetOf(root.id)
        var index = 0
        while (index < folders.size) {
            val parent = folders[index++]
            folderDao.getSubfolders(parent.id).forEach { child ->
                if (seen.add(child.id)) folders.add(child)
            }
        }
        return folders
    }

    private fun FileEntity.toDomain(folderPath: String = ""): FileItem {
        return FileItem(
            id = id,
            originalName = originalName,
            storedName = storedName,
            mimeType = mimeType,
            extension = extension,
            sizeBytes = sizeBytes,
            documentUri = documentUri,
            documentId = documentId,
            folderId = folderId,
            folderPath = folderPath,
            importedAt = importedAt,
            updatedAt = updatedAt,
            sourceKey = sourceKey,
            retentionDuration = retentionDuration,
            expiryTimestamp = expiryTimestamp,
            retentionStatus = retentionStatus,
            reminderStatus = reminderStatus,
            lastReminderTimestamp = lastReminderTimestamp,
            isInRecycleBin = isInRecycleBin,
            recycledAt = recycledAt,
            originalFolderId = originalFolderId,
            originalFolderPath = originalFolderPath,
            originalSourceUri = originalSourceUri
        )
    }

    suspend fun getOrCreateRecycleBinFolder(): FolderEntity? {
        val rootFolders = folderDao.getRootFolders()
        val existing = rootFolders.firstOrNull { it.name.equals(SafStorageManager.RECYCLE_BIN_FOLDER_NAME, ignoreCase = true) }
        if (existing != null) return existing

        val config = storageConfigDao?.getStorageConfig() ?: return null
        val treeUri = Uri.parse(config.treeUri)
        when (val binResult = safStorageManager.getOrCreateRecycleBinDirectory(treeUri)) {
            is AppResult.Success -> {
                val binDoc = binResult.data
                val entity = FolderEntity(
                    name = SafStorageManager.RECYCLE_BIN_FOLDER_NAME,
                    parentId = null,
                    documentId = binDoc.uri.toString(),
                    documentUri = binDoc.uri.toString()
                )
                val id = folderDao.insertFolder(entity)
                return entity.copy(id = id)
            }
            else -> return null
        }
    }

    suspend fun setRetentionTimer(fileId: Long, duration: com.example.intelligentfileorganizer.domain.model.RetentionDuration): AppResult<FileItem> {
        val entity = fileDao.getFileById(fileId) ?: return AppResult.Error("File record not found.")
        val now = System.currentTimeMillis()
        val expiryTime: Long? = when {
            duration == com.example.intelligentfileorganizer.domain.model.RetentionDuration.FOREVER -> null
            duration.days != null -> now + java.util.concurrent.TimeUnit.DAYS.toMillis(duration.days.toLong())
            duration.months != null -> {
                val cal = java.util.Calendar.getInstance()
                cal.timeInMillis = now
                cal.add(java.util.Calendar.MONTH, duration.months)
                cal.timeInMillis
            }
            else -> null
        }

        val updated = entity.copy(
            retentionDuration = duration.label,
            expiryTimestamp = expiryTime,
            retentionStatus = if (expiryTime == null) com.example.intelligentfileorganizer.domain.model.RetentionStatus.KEPT.name else com.example.intelligentfileorganizer.domain.model.RetentionStatus.ACTIVE.name,
            updatedAt = now
        )
        fileDao.updateFile(updated)
        val folderName = folderDao.getFolderById(updated.folderId)?.name.orEmpty()
        return AppResult.Success(updated.toDomain(folderName))
    }

    suspend fun markFileKept(fileId: Long): AppResult<FileItem> {
        val entity = fileDao.getFileById(fileId) ?: return AppResult.Error("File record not found.")
        val updated = entity.copy(
            retentionDuration = com.example.intelligentfileorganizer.domain.model.RetentionDuration.FOREVER.label,
            expiryTimestamp = null,
            retentionStatus = com.example.intelligentfileorganizer.domain.model.RetentionStatus.KEPT.name,
            updatedAt = System.currentTimeMillis()
        )
        fileDao.updateFile(updated)
        val folderName = folderDao.getFolderById(updated.folderId)?.name.orEmpty()
        return AppResult.Success(updated.toDomain(folderName))
    }

    suspend fun recordRemindLater(fileId: Long, delayHours: Long = 24): AppResult<FileItem> {
        val entity = fileDao.getFileById(fileId) ?: return AppResult.Error("File record not found.")
        val now = System.currentTimeMillis()
        val nextExpiry = now + java.util.concurrent.TimeUnit.HOURS.toMillis(delayHours)
        val updated = entity.copy(
            expiryTimestamp = nextExpiry,
            reminderStatus = "REMIND_LATER",
            lastReminderTimestamp = now,
            retentionStatus = com.example.intelligentfileorganizer.domain.model.RetentionStatus.ACTIVE.name,
            updatedAt = now
        )
        fileDao.updateFile(updated)
        val folderName = folderDao.getFolderById(updated.folderId)?.name.orEmpty()
        return AppResult.Success(updated.toDomain(folderName))
    }

    suspend fun moveToRecycleBin(fileId: Long): AppResult<FileItem> {
        val entity = fileDao.getFileById(fileId) ?: return AppResult.Error("File not found.")
        if (entity.isInRecycleBin) return AppResult.Success(entity.toDomain("Recycle Bin"))

        val originalFolder = folderDao.getFolderById(entity.folderId)
        val originalFolderName = originalFolder?.name ?: "Root"
        val now = System.currentTimeMillis()
        val purgeTimestamp = now + TimeUnit.DAYS.toMillis(RECYCLE_BIN_RETENTION_DAYS)

        if (recycleBinDir != null) {
            val safeName = FileNameUtils.sanitizeFileName(entity.storedName, fallback = "file_${entity.id}")
            val privateBinFile = File(recycleBinDir, "${entity.id}_$safeName")
            val sourceUri = Uri.parse(entity.documentUri)

            val copyResult = safStorageManager.copyToPrivateFile(sourceUri, privateBinFile)
            if (copyResult is AppResult.Error) {
                return AppResult.Error(copyResult.message, copyResult.cause)
            }

            val deletedFromStorage = safStorageManager.deleteDocument(sourceUri)
            if (!deletedFromStorage && safStorageManager.getDocumentInfo(sourceUri) != null) {
                runCatching { if (privateBinFile.exists()) privateBinFile.delete() }
                return AppResult.Error("Could not remove the file from device storage.")
            }

            val finalEntity = entity.copy(
                documentUri = Uri.fromFile(privateBinFile).toString(),
                documentId = privateBinFile.canonicalPath,
                isInRecycleBin = true,
                recycledAt = now,
                originalFolderId = entity.folderId,
                originalFolderPath = originalFolderName,
                retentionStatus = com.example.intelligentfileorganizer.domain.model.RetentionStatus.RECYCLED.name,
                expiryTimestamp = purgeTimestamp,
                updatedAt = now
            )
            fileDao.updateFile(finalEntity)
            return AppResult.Success(finalEntity.toDomain("Recycle Bin"))
        }

        val binFolder = getOrCreateRecycleBinFolder()
            ?: return AppResult.Error("Failed to access or create Recycle Bin folder.")

        val moveResult = moveFileToFolder(fileId, binFolder.id)
        if (moveResult is AppResult.Error) {
            return AppResult.Error("Failed to move file to Recycle Bin: ${moveResult.message}", moveResult.cause)
        }

        val updatedEntity = fileDao.getFileById(fileId) ?: return AppResult.Error("File missing after move.")
        val finalEntity = updatedEntity.copy(
            isInRecycleBin = true,
            recycledAt = now,
            originalFolderId = entity.folderId,
            originalFolderPath = originalFolderName,
            retentionStatus = com.example.intelligentfileorganizer.domain.model.RetentionStatus.RECYCLED.name,
            expiryTimestamp = purgeTimestamp,
            updatedAt = now
        )
        fileDao.updateFile(finalEntity)
        return AppResult.Success(finalEntity.toDomain(binFolder.name))
    }

    suspend fun restoreFromRecycleBin(fileId: Long): AppResult<FileItem> {
        val entity = fileDao.getFileById(fileId) ?: return AppResult.Error("File not found.")
        if (!entity.isInRecycleBin) return AppResult.Success(entity.toDomain())

        // Target folder is originalFolderId, or fallback to first available non-bin root folder
        val targetFolderId = entity.originalFolderId?.let { id ->
            folderDao.getFolderById(id)?.takeIf {
                !it.name.equals(SafStorageManager.RECYCLE_BIN_FOLDER_NAME, ignoreCase = true)
            }?.id
        } ?: folderDao.getRootFolders().firstOrNull {
            !it.name.equals(SafStorageManager.RECYCLE_BIN_FOLDER_NAME, ignoreCase = true)
        }?.id
            ?: return AppResult.Error("No valid folder available to restore file to.")

        val destinationFolder = folderDao.getFolderById(targetFolderId)
            ?: return AppResult.Error("Destination folder not found.")

        val sourceUri = Uri.parse(entity.documentUri)
        if (sourceUri.scheme == "file") {
            val copyResult = fileMoveStorage.saveFileToFolder(
                sourceUri = sourceUri,
                destinationFolderUri = Uri.parse(destinationFolder.documentUri),
                desiredFileName = entity.storedName,
                mimeType = entity.mimeType
            )
            if (copyResult is AppResult.Error) {
                return AppResult.Error("Failed to restore file: ${copyResult.message}", copyResult.cause)
            }
            val copied = (copyResult as AppResult.Success).data
            val restoredEntity = entity.copy(
                storedName = copied.storedName,
                sizeBytes = copied.sizeBytes,
                documentUri = copied.documentUri.toString(),
                documentId = copied.documentId,
                folderId = targetFolderId,
                isInRecycleBin = false,
                recycledAt = null,
                originalFolderId = null,
                originalFolderPath = null,
                retentionDuration = null,
                expiryTimestamp = null,
                retentionStatus = com.example.intelligentfileorganizer.domain.model.RetentionStatus.ACTIVE.name,
                updatedAt = System.currentTimeMillis()
            )
            fileDao.updateFile(restoredEntity)
            runCatching { sourceUri.path?.let { File(it).delete() } }
            return AppResult.Success(restoredEntity.toDomain(destinationFolder.name))
        }

        val moveResult = moveFileToFolder(fileId, targetFolderId)
        if (moveResult is AppResult.Error) {
            return AppResult.Error("Failed to restore file: ${moveResult.message}", moveResult.cause)
        }

        val updatedEntity = fileDao.getFileById(fileId) ?: return AppResult.Error("File missing after restore.")
        val finalEntity = updatedEntity.copy(
            isInRecycleBin = false,
            recycledAt = null,
            originalFolderId = null,
            originalFolderPath = null,
            retentionDuration = null,
            expiryTimestamp = null,
            retentionStatus = com.example.intelligentfileorganizer.domain.model.RetentionStatus.ACTIVE.name,
            updatedAt = System.currentTimeMillis()
        )
        fileDao.updateFile(finalEntity)
        return AppResult.Success(finalEntity.toDomain(destinationFolder.name))
    }

    suspend fun purgeExpiredRecycleBinFiles(now: Long = System.currentTimeMillis()): Int {
        val maxAgeMillis = TimeUnit.DAYS.toMillis(RECYCLE_BIN_RETENTION_DAYS)
        var purgedCount = 0
        for (entity in fileDao.getRecycleBinFiles()) {
            val expiredByAge = entity.recycledAt != null && (now - entity.recycledAt) >= maxAgeMillis
            val expiredByTimestamp = entity.expiryTimestamp != null && now >= entity.expiryTimestamp
            if (expiredByAge || expiredByTimestamp) {
                if (deleteFile(entity.id)) {
                    purgedCount++
                }
            }
        }
        recycledFolderStore?.getAll()?.forEach { folder ->
            val expiredByAge = (now - folder.recycledAt) >= maxAgeMillis
            val expiredByTimestamp = now >= folder.expiryTimestamp
            if (expiredByAge || expiredByTimestamp) {
                if (permanentlyDeleteRecycledFolder(folder.id)) {
                    purgedCount++
                }
            }
        }
        return purgedCount
    }

    fun observeRecycledFolders(): Flow<List<RecycledFolderItem>> =
        recycledFolderStore?.recycledFolders ?: kotlinx.coroutines.flow.flowOf(emptyList())

    suspend fun moveFolderToRecycleBin(
        folderId: Long,
        expectedSummary: SafFolderSummary
    ): AppResult<RecycledFolderItem> = withContext(NonCancellable) {
        val binDir = recycleBinDir
            ?: return@withContext AppResult.Error("Recycle Bin storage is unavailable.")
        val store = recycledFolderStore
            ?: return@withContext AppResult.Error("Recycle Bin folder store is unavailable.")
        val root = folderDao.getFolderById(folderId)
            ?: return@withContext AppResult.Error("The selected folder could not be found.")
        if (root.name.equals(SafStorageManager.RECYCLE_BIN_FOLDER_NAME, ignoreCase = true)) {
            return@withContext AppResult.Error("The Recycle Bin folder cannot be deleted.")
        }

        val subtreeFolders = getFolderSubtree(root)
        val relPathById = mutableMapOf<Long, String>()
        relPathById[root.id] = ""
        val archivedSubfolders = mutableListOf<RecycledArchivedSubfolder>()
        for (folder in subtreeFolders) {
            if (folder.id == root.id) continue
            val parentRel = folder.parentId?.let { relPathById[it] }.orEmpty()
            val rel = if (parentRel.isEmpty()) folder.name else "$parentRel/${folder.name}"
            relPathById[folder.id] = rel
            archivedSubfolders += RecycledArchivedSubfolder(
                relativePath = rel,
                name = folder.name,
                parentRelativePath = parentRel.ifEmpty { null },
                createdAt = folder.createdAt
            )
        }

        val subtreeFiles = subtreeFolders.flatMap { folder ->
            fileDao.getFilesByFolder(folder.id)
        }

        val now = System.currentTimeMillis()
        val binId = "folder_${root.id}_$now"
        val archiveDir = File(File(binDir, "folders"), binId).apply { mkdirs() }
        archivedSubfolders.forEach { sub ->
            File(archiveDir, sub.relativePath).mkdirs()
        }

        val archivedFiles = mutableListOf<RecycledArchivedFile>()
        var totalSizeBytes = 0L
        for ((index, file) in subtreeFiles.withIndex()) {
            val folderRel = relPathById[file.folderId].orEmpty()
            val safeName = FileNameUtils.sanitizeFileName(file.storedName, fallback = "file_${file.id}")
            val archiveFileName = "${index}_$safeName"
            val relArchivePath = if (folderRel.isEmpty()) archiveFileName else "$folderRel/$archiveFileName"
            val targetArchiveFile = File(archiveDir, relArchivePath)
            val copyResult = safStorageManager.copyToPrivateFile(Uri.parse(file.documentUri), targetArchiveFile)
            if (copyResult is AppResult.Error) {
                archiveDir.deleteRecursively()
                return@withContext AppResult.Error(copyResult.message, copyResult.cause)
            }
            val copiedBytes = (copyResult as AppResult.Success).data
            totalSizeBytes += if (file.sizeBytes > 0L) file.sizeBytes else copiedBytes
            archivedFiles += RecycledArchivedFile(
                relativeArchivePath = relArchivePath,
                folderRelativePath = folderRel,
                originalName = file.originalName,
                storedName = file.storedName,
                mimeType = file.mimeType,
                extension = file.extension,
                sizeBytes = if (file.sizeBytes > 0L) file.sizeBytes else copiedBytes,
                importedAt = file.importedAt,
                sourceKey = file.sourceKey,
                originalSourceUri = file.originalSourceUri
            )
        }

        val originalParentPath = resolveReadableParentPath(root.parentId)

        when (val deleteResult = deleteFolderWithoutCancellation(folderId, expectedSummary)) {
            is AppResult.Error -> {
                archiveDir.deleteRecursively()
                return@withContext AppResult.Error(deleteResult.message, deleteResult.cause)
            }
            AppResult.Loading -> {
                archiveDir.deleteRecursively()
                return@withContext AppResult.Error("Folder deletion did not complete.")
            }
            is AppResult.Success -> {
                val item = RecycledFolderItem(
                    id = binId,
                    name = root.name,
                    originalParentId = root.parentId,
                    originalParentPath = originalParentPath,
                    recycledAt = now,
                    expiryTimestamp = now + TimeUnit.DAYS.toMillis(RECYCLE_BIN_RETENTION_DAYS),
                    totalFilesCount = archivedFiles.size,
                    totalSubfoldersCount = archivedSubfolders.size,
                    totalSizeBytes = totalSizeBytes,
                    archiveDirPath = archiveDir.canonicalPath,
                    subfolders = archivedSubfolders,
                    files = archivedFiles
                )
                store.add(item)
                return@withContext AppResult.Success(item)
            }
        }
    }

    suspend fun restoreFolderFromRecycleBin(recycledFolderId: String): AppResult<com.example.intelligentfileorganizer.domain.model.FolderItem> =
        withContext(NonCancellable) {
            val store = recycledFolderStore
                ?: return@withContext AppResult.Error("Recycle Bin folder store is unavailable.")
            val item = store.getById(recycledFolderId)
                ?: return@withContext AppResult.Error("Deleted folder could not be found in Recycle Bin.")
            val config = storageConfigDao?.getStorageConfig()
                ?: return@withContext AppResult.Error("Storage is not configured.")

            val parentEntity = item.originalParentId?.let { folderDao.getFolderById(it) }
            val targetParentId = parentEntity?.id
            val targetParentUri = if (parentEntity != null) {
                Uri.parse(parentEntity.documentUri)
            } else {
                when (val rootResult = safStorageManager.getOrCreateAppRootDirectory(Uri.parse(config.treeUri))) {
                    is AppResult.Success -> rootResult.data.uri
                    is AppResult.Error -> return@withContext AppResult.Error(rootResult.message, rootResult.cause)
                    AppResult.Loading -> return@withContext AppResult.Error("Storage is busy.")
                }
            }

            val existingSiblingNames = (if (targetParentId == null) {
                folderDao.getRootFolders()
            } else {
                folderDao.getSubfolders(targetParentId)
            }).mapTo(mutableSetOf()) { it.name }
            val restoredRootName = FileNameUtils.generateUniqueName(item.name, existingSiblingNames)

            val rootDirResult = safStorageManager.createDirectory(targetParentUri, restoredRootName)
            if (rootDirResult is AppResult.Error) {
                return@withContext AppResult.Error(rootDirResult.message, rootDirResult.cause)
            }
            val rootDoc = (rootDirResult as AppResult.Success).data
            val restoredRootId = folderDao.insertFolder(
                FolderEntity(
                    name = rootDoc.name ?: restoredRootName,
                    parentId = targetParentId,
                    documentId = rootDoc.uri.toString(),
                    documentUri = rootDoc.uri.toString(),
                    createdAt = System.currentTimeMillis()
                )
            )

            val restoredFoldersByRelPath = mutableMapOf<String, Pair<Long, Uri>>()
            restoredFoldersByRelPath[""] = restoredRootId to rootDoc.uri

            for (sub in item.subfolders) {
                val (parentId, parentUri) = restoredFoldersByRelPath[sub.parentRelativePath.orEmpty()]
                    ?: (restoredRootId to rootDoc.uri)
                val subDirResult = safStorageManager.createDirectory(parentUri, sub.name)
                if (subDirResult is AppResult.Success) {
                    val subDoc = subDirResult.data
                    val subId = folderDao.insertFolder(
                        FolderEntity(
                            name = subDoc.name ?: sub.name,
                            parentId = parentId,
                            documentId = subDoc.uri.toString(),
                            documentUri = subDoc.uri.toString(),
                            createdAt = sub.createdAt
                        )
                    )
                    restoredFoldersByRelPath[sub.relativePath] = subId to subDoc.uri
                }
            }

            val archiveDir = File(item.archiveDirPath)
            for (archivedFile in item.files) {
                val sourceFile = File(archiveDir, archivedFile.relativeArchivePath)
                if (!sourceFile.exists()) continue
                val (destFolderId, destFolderUri) = restoredFoldersByRelPath[archivedFile.folderRelativePath]
                    ?: (restoredRootId to rootDoc.uri)
                val savedResult = fileMoveStorage.saveFileToFolder(
                    sourceUri = Uri.fromFile(sourceFile),
                    destinationFolderUri = destFolderUri,
                    desiredFileName = archivedFile.storedName,
                    mimeType = archivedFile.mimeType
                )
                if (savedResult is AppResult.Success) {
                    val savedDoc = savedResult.data
                    val safeSourceKey = archivedFile.sourceKey?.takeIf { key ->
                        fileDao.getFileBySourceKey(key) == null
                    }
                    fileDao.insertFile(
                        FileEntity(
                            originalName = archivedFile.originalName,
                            storedName = savedDoc.storedName,
                            mimeType = archivedFile.mimeType,
                            extension = archivedFile.extension,
                            sizeBytes = savedDoc.sizeBytes,
                            documentUri = savedDoc.documentUri.toString(),
                            documentId = savedDoc.documentId,
                            folderId = destFolderId,
                            importedAt = archivedFile.importedAt,
                            updatedAt = System.currentTimeMillis(),
                            sourceKey = safeSourceKey,
                            originalSourceUri = archivedFile.originalSourceUri
                        )
                    )
                }
            }

            store.remove(recycledFolderId)
            runCatching { archiveDir.deleteRecursively() }

            AppResult.Success(
                com.example.intelligentfileorganizer.domain.model.FolderItem(
                    id = restoredRootId,
                    name = rootDoc.name ?: restoredRootName,
                    parentId = targetParentId,
                    documentId = rootDoc.uri.toString(),
                    documentUri = rootDoc.uri.toString(),
                    subfoldersCount = item.totalSubfoldersCount,
                    filesCount = item.totalFilesCount
                )
            )
        }

    fun permanentlyDeleteRecycledFolder(recycledFolderId: String): Boolean {
        val removed = recycledFolderStore?.remove(recycledFolderId) ?: return false
        runCatching { File(removed.archiveDirPath).deleteRecursively() }
        return true
    }

    private suspend fun resolveReadableParentPath(parentId: Long?): String {
        if (parentId == null) return "Root"
        val segments = mutableListOf<String>()
        var current: Long? = parentId
        while (current != null) {
            val folder = folderDao.getFolderById(current) ?: break
            segments.add(0, folder.name)
            current = folder.parentId
        }
        return if (segments.isEmpty()) "Root" else segments.joinToString(" › ")
    }

    fun observeRecycleBinFiles(): Flow<List<FileItem>> {
        return fileDao.observeRecycleBinFiles().map { list ->
            list.map { it.toDomain(folderPath = it.originalFolderPath.orEmpty().ifEmpty { "Original Folder" }) }
        }
    }

    fun observeFileById(fileId: Long): Flow<FileItem?> {
        return fileDao.observeFileById(fileId).map { entity ->
            if (entity == null) null
            else {
                val folderName = folderDao.getFolderById(entity.folderId)?.name.orEmpty()
                entity.toDomain(folderPath = folderName)
            }
        }
    }

    fun observeFileByDocumentUri(documentUri: String): Flow<FileItem?> {
        return fileDao.observeFileByDocumentUri(documentUri).map { entity ->
            if (entity == null) null
            else {
                val folderName = folderDao.getFolderById(entity.folderId)?.name.orEmpty()
                entity.toDomain(folderPath = folderName)
            }
        }
    }

    companion object {
        private const val TAG = "FileRepository"
        const val RECYCLE_BIN_RETENTION_DAYS = 30L
    }
}

