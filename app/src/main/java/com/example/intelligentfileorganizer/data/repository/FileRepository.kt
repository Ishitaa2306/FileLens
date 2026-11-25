package com.example.intelligentfileorganizer.data.repository

import android.net.Uri
import android.util.Log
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

class FileRepository(
    private val fileDao: FileDao,
    private val folderDao: FolderDao,
    private val safStorageManager: SafStorageManager,
    private val analysisRepository: AnalysisRepository,
    private val fileMoveStorage: FileMoveStorage = safStorageManager,
    private val organizationActivityDao: OrganizationActivityDao? = null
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
        sourceKey: String? = null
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
            sourceKey = sourceKey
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

        if (newFullName == entity.storedName) {
            return AppResult.Success(entity.toDomain())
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

        return AppResult.Success(updatedEntity.toDomain())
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
            updatedAt = updatedAt
        )
    }

    private companion object {
        const val TAG = "FileRepository"
    }
}

