package com.example.intelligentfileorganizer.data.repository

import android.net.Uri
import com.example.intelligentfileorganizer.data.local.dao.FileDao
import com.example.intelligentfileorganizer.data.local.dao.FolderDao
import com.example.intelligentfileorganizer.data.local.dao.OrganizationActivityDao
import com.example.intelligentfileorganizer.data.local.entity.FolderEntity
import com.example.intelligentfileorganizer.domain.model.FolderItem
import com.example.intelligentfileorganizer.storage.SafDirectoryEntry
import com.example.intelligentfileorganizer.storage.SafFolderSummary
import com.example.intelligentfileorganizer.storage.SafStorageManager
import com.example.intelligentfileorganizer.util.AppResult
import com.example.intelligentfileorganizer.util.FileNameUtils
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class FolderRepository(
    private val folderDao: FolderDao,
    private val storageRepository: StorageRepository,
    private val safStorageManager: SafStorageManager,
    private val fileDao: FileDao? = null,
    private val organizationActivityDao: OrganizationActivityDao? = null
) {

    fun observeRootFolders(): Flow<List<FolderItem>> {
        return folderDao.observeRootFolders().map { list ->
            list.filterNot { it.name.equals(SafStorageManager.RECYCLE_BIN_FOLDER_NAME, ignoreCase = true) }
                .map { it.toDomain(subfolders = folderDao.countSubfolders(it.id), files = folderDao.countFilesInFolder(it.id)) }
        }
    }

    fun observeSubfolders(parentId: Long): Flow<List<FolderItem>> {
        return folderDao.observeSubfolders(parentId).map { list ->
            list.map { it.toDomain(subfolders = folderDao.countSubfolders(it.id), files = folderDao.countFilesInFolder(it.id)) }
        }
    }

    suspend fun getFolderById(folderId: Long): FolderItem? {
        val entity = folderDao.getFolderById(folderId) ?: return null
        return entity.toDomain(
            subfolders = folderDao.countSubfolders(entity.id),
            files = folderDao.countFilesInFolder(entity.id)
        )
    }

    suspend fun getAllFoldersWithPaths(): List<FolderItem> {
        return folderDao.getAllFolders().map { entity ->
            entity.toDomain(
                subfolders = folderDao.countSubfolders(entity.id),
                files = folderDao.countFilesInFolder(entity.id)
            ).copy(readablePath = getReadablePath(entity.id))
        }
    }

    suspend fun previewFolderDeletion(folderId: Long): AppResult<SafFolderSummary> {
        val entity = folderDao.getFolderById(folderId)
            ?: return AppResult.Error("The selected folder could not be found.")
        return safStorageManager.previewFolderDeletion(Uri.parse(entity.documentUri))
    }

    suspend fun createFolder(name: String, parentId: Long?): AppResult<FolderItem> {
        val config = storageRepository.getStorageConfig()
            ?: return AppResult.Error("Storage is not configured yet. Please select a Documents folder first.")

        val parentUri: Uri = if (parentId == null) {
            // Major folder: parent is app root directory inside treeUri
            val rootResult = safStorageManager.getOrCreateAppRootDirectory(Uri.parse(config.treeUri))
            if (rootResult is AppResult.Error) {
                return AppResult.Error(rootResult.message, rootResult.cause)
            }
            (rootResult as AppResult.Success).data.uri
        } else {
            // Subfolder: parent is existing folder entity
            val parentEntity = folderDao.getFolderById(parentId)
                ?: return AppResult.Error("Parent folder not found in database.")
            Uri.parse(parentEntity.documentUri)
        }

        // Create directory in SAF
        val dirResult = safStorageManager.createDirectory(parentUri, name)
        if (dirResult is AppResult.Error) {
            return AppResult.Error(dirResult.message, dirResult.cause)
        }
        val createdDoc = (dirResult as AppResult.Success).data

        // Save folder metadata in Room
        val entity = FolderEntity(
            name = createdDoc.name ?: name,
            parentId = parentId,
            documentId = createdDoc.uri.toString(),
            documentUri = createdDoc.uri.toString(),
            createdAt = System.currentTimeMillis()
        )
        val insertedId = folderDao.insertFolder(entity)

        return AppResult.Success(
            entity.copy(id = insertedId).toDomain(subfolders = 0, files = 0)
        )
    }

    /**
     * Renames a folder in both SAF system storage and Room, refreshing descendant URIs and activity paths.
     */
    suspend fun renameFolder(folderId: Long, newName: String): AppResult<FolderItem> {
        val folderEntity = folderDao.getFolderById(folderId)
            ?: return AppResult.Error("The selected folder could not be found.")

        if (folderEntity.name.equals(SafStorageManager.RECYCLE_BIN_FOLDER_NAME, ignoreCase = true)) {
            return AppResult.Error("The Recycle Bin folder cannot be renamed.")
        }

        val sanitized = FileNameUtils.sanitizeFileName(newName, fallback = folderEntity.name)
        if (sanitized.equals(SafStorageManager.RECYCLE_BIN_FOLDER_NAME, ignoreCase = true)) {
            return AppResult.Error("'$sanitized' is reserved for system use.")
        }

        if (sanitized == folderEntity.name) {
            return AppResult.Success(
                folderEntity.toDomain(
                    subfolders = folderDao.countSubfolders(folderId),
                    files = folderDao.countFilesInFolder(folderId)
                ).copy(readablePath = getReadablePath(folderId))
            )
        }

        val siblings = if (folderEntity.parentId == null) {
            folderDao.getRootFolders()
        } else {
            folderDao.getSubfolders(folderEntity.parentId)
        }
        if (siblings.any { it.id != folderId && it.name.equals(sanitized, ignoreCase = true) }) {
            return AppResult.Error("A folder named '$sanitized' already exists here.")
        }

        val renameResult = safStorageManager.renameDocument(Uri.parse(folderEntity.documentUri), sanitized)
        if (renameResult is AppResult.Error) {
            return AppResult.Error(renameResult.message, renameResult.cause)
        }
        val updatedUri = (renameResult as AppResult.Success).data
        val actualName = safStorageManager.getDocumentInfo(updatedUri)?.name ?: sanitized

        val updatedEntity = folderEntity.copy(
            name = actualName,
            documentId = updatedUri.toString(),
            documentUri = updatedUri.toString()
        )
        folderDao.updateFolder(updatedEntity)

        refreshSubtreeReferences(folderId = folderId, folderUri = updatedUri)
        updateActivityPathsForSubtree(folderId)

        return AppResult.Success(
            updatedEntity.toDomain(
                subfolders = folderDao.countSubfolders(folderId),
                files = folderDao.countFilesInFolder(folderId)
            ).copy(readablePath = getReadablePath(folderId))
        )
    }

    /**
     * Reconciles Room folder metadata with SAF system storage so renames performed outside FileLens
     * (e.g., via the Android Files app) are reflected in FileLens without losing files or timers.
     */
    suspend fun syncWithStorage(openedFolderId: Long? = null) {
        val config = storageRepository.getStorageConfig() ?: return
        if (!config.isConfigured) return
        val treeUri = Uri.parse(config.treeUri)
        if (!safStorageManager.hasValidPermission(treeUri)) return

        val rootDirResult = safStorageManager.getOrCreateAppRootDirectory(treeUri)
        val rootDoc = (rootDirResult as? AppResult.Success)?.data ?: return

        syncFolderLevel(parentId = null, parentUri = rootDoc.uri)
        if (openedFolderId != null) {
            folderDao.getFolderById(openedFolderId)?.let { folder ->
                syncFilesInFolder(folder.id, Uri.parse(folder.documentUri))
            }
        }
    }

    private suspend fun syncFolderLevel(parentId: Long?, parentUri: Uri) {
        val safEntries = safStorageManager.listDirectoryEntries(parentUri)
        if (safEntries.isEmpty()) return

        val safDirs = safEntries.filter {
            it.isDirectory && !it.name.equals(SafStorageManager.RECYCLE_BIN_FOLDER_NAME, ignoreCase = true)
        }
        val dbFolders = (if (parentId == null) {
            folderDao.getRootFolders()
        } else {
            folderDao.getSubfolders(parentId)
        }).filter { !it.name.equals(SafStorageManager.RECYCLE_BIN_FOLDER_NAME, ignoreCase = true) }

        val matchedSafUris = mutableSetOf<String>()
        val missingDbFolders = mutableListOf<FolderEntity>()
        val syncedFolders = mutableListOf<Pair<Long, Uri>>()

        for (dbFolder in dbFolders) {
            val exactMatch = safDirs.firstOrNull { it.uri.toString() == dbFolder.documentUri }
                ?: safDirs.firstOrNull { it.name.equals(dbFolder.name, ignoreCase = true) }
            if (exactMatch != null) {
                matchedSafUris.add(exactMatch.uri.toString())
                if (dbFolder.name != exactMatch.name || dbFolder.documentUri != exactMatch.uri.toString()) {
                    folderDao.updateFolder(
                        dbFolder.copy(
                            name = exactMatch.name,
                            documentId = exactMatch.uri.toString(),
                            documentUri = exactMatch.uri.toString()
                        )
                    )
                    refreshSubtreeReferences(dbFolder.id, exactMatch.uri)
                    updateActivityPathsForSubtree(dbFolder.id)
                }
                syncedFolders.add(dbFolder.id to exactMatch.uri)
            } else {
                missingDbFolders.add(dbFolder)
            }
        }

        val unmatchedSafDirs = safDirs.filter { it.uri.toString() !in matchedSafUris }
        if (missingDbFolders.isNotEmpty() && unmatchedSafDirs.isNotEmpty()) {
            val claimedSafUris = mutableSetOf<String>()
            for (missing in missingDbFolders) {
                val candidate = findRenamedSafDirectoryMatch(
                    missingFolder = missing,
                    candidates = unmatchedSafDirs.filter { it.uri.toString() !in claimedSafUris },
                    onlyMissingFolderAtLevel = missingDbFolders.size == 1 && unmatchedSafDirs.size == 1
                )
                if (candidate != null) {
                    claimedSafUris.add(candidate.uri.toString())
                    folderDao.updateFolder(
                        missing.copy(
                            name = candidate.name,
                            documentId = candidate.uri.toString(),
                            documentUri = candidate.uri.toString()
                        )
                    )
                    refreshSubtreeReferences(missing.id, candidate.uri)
                    updateActivityPathsForSubtree(missing.id)
                    syncedFolders.add(missing.id to candidate.uri)
                }
            }
        }

        for ((childId, childUri) in syncedFolders) {
            syncFolderLevel(parentId = childId, parentUri = childUri)
        }
    }

    private suspend fun findRenamedSafDirectoryMatch(
        missingFolder: FolderEntity,
        candidates: List<SafDirectoryEntry>,
        onlyMissingFolderAtLevel: Boolean
    ): SafDirectoryEntry? {
        if (candidates.isEmpty()) return null
        val expectedFileNames = fileDao?.getFilesByFolder(missingFolder.id)
            ?.map { it.storedName.lowercase() }
            ?.toSet()
            .orEmpty()
        val expectedSubfolderNames = folderDao.getSubfolders(missingFolder.id)
            .map { it.name.lowercase() }
            .toSet()

        if (expectedFileNames.isEmpty() && expectedSubfolderNames.isEmpty()) {
            return if (onlyMissingFolderAtLevel) candidates.firstOrNull() else null
        }

        var bestCandidate: SafDirectoryEntry? = null
        var bestScore = 0
        for (candidate in candidates) {
            val children = safStorageManager.listDirectoryEntries(candidate.uri)
            val childFileNames = children.filter { !it.isDirectory }.mapTo(mutableSetOf()) { it.name.lowercase() }
            val childDirNames = children.filter { it.isDirectory }.mapTo(mutableSetOf()) { it.name.lowercase() }
            val score = expectedFileNames.count { it in childFileNames } +
                expectedSubfolderNames.count { it in childDirNames }
            if (score > bestScore) {
                bestScore = score
                bestCandidate = candidate
            }
        }
        return if (bestScore > 0) bestCandidate else null
    }

    private suspend fun syncFilesInFolder(folderId: Long, folderUri: Uri) {
        val dao = fileDao ?: return
        val safFiles = safStorageManager.listDirectoryEntries(folderUri).filter { !it.isDirectory }
        if (safFiles.isEmpty()) return

        val dbFiles = dao.getFilesByFolder(folderId)
        val matchedSafUris = mutableSetOf<String>()
        val missingDbFiles = mutableListOf<com.example.intelligentfileorganizer.data.local.entity.FileEntity>()

        for (file in dbFiles) {
            val match = safFiles.firstOrNull { it.uri.toString() == file.documentUri }
                ?: safFiles.firstOrNull { it.name.equals(file.storedName, ignoreCase = true) }
            if (match != null) {
                matchedSafUris.add(match.uri.toString())
                if (file.storedName != match.name || file.documentUri != match.uri.toString()) {
                    dao.updateFile(
                        file.copy(
                            storedName = match.name,
                            extension = FileNameUtils.extractExtension(match.name),
                            documentUri = match.uri.toString(),
                            documentId = match.documentId,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                }
            } else {
                missingDbFiles.add(file)
            }
        }

        val unmatchedSafFiles = safFiles.filter { it.uri.toString() !in matchedSafUris }
        if (missingDbFiles.size == 1 && unmatchedSafFiles.size == 1) {
            val file = missingDbFiles.first()
            val safFile = unmatchedSafFiles.first()
            if (file.sizeBytes <= 0L || safFile.sizeBytes <= 0L || file.sizeBytes == safFile.sizeBytes) {
                dao.updateFile(
                    file.copy(
                        storedName = safFile.name,
                        extension = FileNameUtils.extractExtension(safFile.name),
                        documentUri = safFile.uri.toString(),
                        documentId = safFile.documentId,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    private suspend fun refreshSubtreeReferences(folderId: Long, folderUri: Uri) {
        val entries = safStorageManager.listDirectoryEntries(folderUri)
        if (entries.isEmpty()) return

        val dao = fileDao
        if (dao != null) {
            val files = dao.getFilesByFolder(folderId)
            val fileEntries = entries.filter { !it.isDirectory }
            for (file in files) {
                val match = fileEntries.firstOrNull { it.name.equals(file.storedName, ignoreCase = true) }
                    ?: continue
                if (file.documentUri != match.uri.toString() || file.documentId != match.documentId) {
                    dao.updateFile(
                        file.copy(
                            documentUri = match.uri.toString(),
                            documentId = match.documentId
                        )
                    )
                }
            }
        }

        val subfolders = folderDao.getSubfolders(folderId)
        val dirEntries = entries.filter { it.isDirectory }
        for (sub in subfolders) {
            val match = dirEntries.firstOrNull { it.name.equals(sub.name, ignoreCase = true) } ?: continue
            if (sub.documentUri != match.uri.toString() || sub.documentId != match.uri.toString()) {
                folderDao.updateFolder(
                    sub.copy(
                        documentId = match.uri.toString(),
                        documentUri = match.uri.toString()
                    )
                )
            }
            refreshSubtreeReferences(sub.id, match.uri)
        }
    }

    private suspend fun updateActivityPathsForSubtree(rootFolderId: Long) {
        val activityDao = organizationActivityDao ?: return
        val queue = ArrayDeque<Long>()
        val visited = mutableSetOf<Long>()
        queue.add(rootFolderId)
        while (queue.isNotEmpty()) {
            val id = queue.removeFirst()
            if (!visited.add(id)) continue
            val newPath = getReadablePath(id)
            activityDao.updateDestinationPathForFolder(id, newPath)
            folderDao.getSubfolders(id).forEach { child ->
                queue.add(child.id)
            }
        }
    }

    suspend fun getReadablePath(folderId: Long): String {
        val segments = mutableListOf<String>()
        var currentId: Long? = folderId
        while (currentId != null) {
            val folder = folderDao.getFolderById(currentId) ?: break
            segments.add(0, folder.name)
            currentId = folder.parentId
        }
        return if (segments.isEmpty()) {
            "Documents / ${SafStorageManager.ROOT_DIRECTORY_NAME}"
        } else {
            "Documents / ${SafStorageManager.ROOT_DIRECTORY_NAME} / " + segments.joinToString(" / ")
        }
    }

    private fun FolderEntity.toDomain(subfolders: Int, files: Int): FolderItem {
        return FolderItem(
            id = id,
            name = name,
            parentId = parentId,
            documentId = documentId,
            documentUri = documentUri,
            createdAt = createdAt,
            subfoldersCount = subfolders,
            filesCount = files
        )
    }
}
