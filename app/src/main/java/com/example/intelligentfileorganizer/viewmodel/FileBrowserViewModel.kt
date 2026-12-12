package com.example.intelligentfileorganizer.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.intelligentfileorganizer.data.repository.FileRepository
import com.example.intelligentfileorganizer.data.repository.FolderRepository
import com.example.intelligentfileorganizer.data.repository.StorageRepository
import com.example.intelligentfileorganizer.domain.model.FileItem
import com.example.intelligentfileorganizer.domain.model.FolderDeletionOutcome
import com.example.intelligentfileorganizer.domain.model.FolderItem
import com.example.intelligentfileorganizer.domain.model.RetentionDuration
import com.example.intelligentfileorganizer.retention.RetentionScheduler
import com.example.intelligentfileorganizer.storage.SafFolderSummary
import com.example.intelligentfileorganizer.util.AppResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FileBrowserUiState(
    val currentFolder: FolderItem? = null,
    val subfolders: List<FolderItem> = emptyList(),
    val files: List<FileItem> = emptyList(),
    val filteredSubfolders: List<FolderItem> = emptyList(),
    val filteredFiles: List<FileItem> = emptyList(),
    val searchQuery: String = "",
    val selectedFileForDetails: FileItem? = null,
    val movingFile: FileItem? = null,
    val allFolders: List<FolderItem> = emptyList(),
    val pendingFolderDeletion: PendingFolderDeletion? = null,
    val isPreparingFolderDeletion: Boolean = false,
    val isDeletingFolder: Boolean = false,
    val isCreatingFolder: Boolean = false,
    val breadcrumbPath: String = "Documents / Intelligent File Organizer",
    val isLoading: Boolean = false,
    val isPermissionLost: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

data class PendingFolderDeletion(
    val folder: FolderItem,
    val summary: SafFolderSummary
)

class FileBrowserViewModel(
    private val folderRepository: FolderRepository,
    private val fileRepository: FileRepository,
    private val storageRepository: StorageRepository,
    private val retentionScheduler: RetentionScheduler? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(FileBrowserUiState())
    val uiState: StateFlow<FileBrowserUiState> = _uiState.asStateFlow()

    private val folderHistory = mutableListOf<Long>()

    init {
        checkPermissionAndLoad()
    }

    fun checkPermissionAndLoad() {
        viewModelScope.launch {
            val hasPermission = storageRepository.verifyPermission()
            if (!hasPermission) {
                _uiState.update {
                    it.copy(
                        isPermissionLost = true,
                        errorMessage = "Access to the selected Documents folder has been revoked or expired. Please reconfigure storage."
                    )
                }
            } else {
                val wasLost = _uiState.value.isPermissionLost
                val currentFolderId = _uiState.value.currentFolder?.id
                folderRepository.syncWithStorage(openedFolderId = currentFolderId)
                if (currentFolderId != null) {
                    val refreshedFolder = folderRepository.getFolderById(currentFolderId)
                    val refreshedPath = folderRepository.getReadablePath(currentFolderId)
                    _uiState.update {
                        it.copy(
                            isPermissionLost = false,
                            currentFolder = refreshedFolder ?: it.currentFolder,
                            breadcrumbPath = refreshedPath
                        )
                    }
                } else {
                    _uiState.update { it.copy(isPermissionLost = false) }
                }
                if (wasLost || (_uiState.value.currentFolder == null && _uiState.value.subfolders.isEmpty())) {
                    loadRoot()
                }
            }
        }
    }

    fun loadRoot() {
        folderHistory.clear()
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, searchQuery = "") }
            folderRepository.observeRootFolders().collect { folders ->
                _uiState.update { current ->
                    current.copy(
                        currentFolder = null,
                        subfolders = folders,
                        files = emptyList(),
                        filteredSubfolders = filterFolders(folders, current.searchQuery),
                        filteredFiles = emptyList(),
                        breadcrumbPath = "Documents / Intelligent File Organizer",
                        isLoading = false,
                        errorMessage = null
                    )
                }
            }
        }
    }

    fun openFolder(folder: FolderItem) {
        folderHistory.add(folder.id)
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, currentFolder = folder, searchQuery = "") }
            val path = folderRepository.getReadablePath(folder.id)

            launch {
                folderRepository.observeSubfolders(folder.id).collect { subfolders ->
                    _uiState.update { current ->
                        current.copy(
                            subfolders = subfolders,
                            filteredSubfolders = filterFolders(subfolders, current.searchQuery)
                        )
                    }
                }
            }

            launch {
                fileRepository.observeFilesByFolder(folder.id).collect { files ->
                    _uiState.update { current ->
                        current.copy(
                            files = files,
                            filteredFiles = filterFiles(files, current.searchQuery),
                            breadcrumbPath = path,
                            isLoading = false
                        )
                    }
                }
            }
        }
    }

    fun navigateUp(): Boolean {
        if (folderHistory.isEmpty()) {
            return false
        }
        folderHistory.removeAt(folderHistory.lastIndex)
        if (folderHistory.isEmpty()) {
            loadRoot()
        } else {
            val parentId = folderHistory.last()
            viewModelScope.launch {
                val parentFolder = folderRepository.getFolderById(parentId)
                if (parentFolder != null) {
                    openFolder(parentFolder)
                } else {
                    loadRoot()
                }
            }
        }
        return true
    }

    fun onSearchQueryChanged(query: String) {
        _uiState.update { current ->
            current.copy(
                searchQuery = query,
                filteredSubfolders = filterFolders(current.subfolders, query),
                filteredFiles = filterFiles(current.files, query)
            )
        }
    }

    fun selectFileForDetails(file: FileItem?) {
        _uiState.update { it.copy(selectedFileForDetails = file) }
    }

    fun renameFile(fileId: Long, newName: String) {
        viewModelScope.launch {
            when (val result = fileRepository.renameFile(fileId, newName)) {
                is AppResult.Success -> {
                    // Update details dialog if currently selected
                    if (_uiState.value.selectedFileForDetails?.id == fileId) {
                        _uiState.update { it.copy(selectedFileForDetails = result.data) }
                    }
                }
                is AppResult.Error -> {
                    _uiState.update { it.copy(errorMessage = result.message) }
                }
                AppResult.Loading -> {}
            }
        }
    }

    fun deleteFile(fileId: Long) {
        viewModelScope.launch {
            when (val result = fileRepository.moveToRecycleBin(fileId)) {
                is AppResult.Success -> {
                    retentionScheduler?.cancelTimer(fileId)
                    retentionScheduler?.scheduleRecycleBinPurge(fileId)
                    if (_uiState.value.selectedFileForDetails?.id == fileId) {
                        _uiState.update { it.copy(selectedFileForDetails = null) }
                    }
                    _uiState.update {
                        it.copy(statusMessage = "Moved to Recycle Bin. Will be permanently deleted in 30 days.")
                    }
                }
                is AppResult.Error -> {
                    _uiState.update { it.copy(errorMessage = result.message) }
                }
                AppResult.Loading -> Unit
            }
        }
    }

    fun createFolder(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isCreatingFolder = true, errorMessage = null) }
            val parentId = _uiState.value.currentFolder?.id
            when (val result = folderRepository.createFolder(trimmed, parentId)) {
                is AppResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isCreatingFolder = false,
                            statusMessage = "Folder '${result.data.name}' created."
                        )
                    }
                }
                is AppResult.Error -> {
                    _uiState.update {
                        it.copy(isCreatingFolder = false, errorMessage = result.message)
                    }
                }
                AppResult.Loading -> {
                    _uiState.update { it.copy(isCreatingFolder = false) }
                }
            }
        }
    }

    fun renameFolder(folderId: Long, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            when (val result = folderRepository.renameFolder(folderId, trimmed)) {
                is AppResult.Success -> {
                    val updated = result.data
                    val currentId = _uiState.value.currentFolder?.id
                    if (currentId != null) {
                        val refreshedPath = folderRepository.getReadablePath(currentId)
                        val refreshedCurrent = if (currentId == folderId) updated else _uiState.value.currentFolder
                        _uiState.update {
                            it.copy(
                                currentFolder = refreshedCurrent,
                                breadcrumbPath = refreshedPath,
                                statusMessage = "Folder renamed to '${updated.name}'."
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(statusMessage = "Folder renamed to '${updated.name}'.")
                        }
                    }
                }
                is AppResult.Error -> {
                    _uiState.update { it.copy(errorMessage = result.message) }
                }
                AppResult.Loading -> Unit
            }
        }
    }

    fun setFileRetentionTimer(fileId: Long, duration: RetentionDuration) {
        viewModelScope.launch {
            when (val result = fileRepository.setRetentionTimer(fileId, duration)) {
                is AppResult.Success -> {
                    val updated = result.data
                    if (duration == RetentionDuration.FOREVER) {
                        retentionScheduler?.cancelTimer(fileId)
                    } else {
                        val expiry = updated.expiryTimestamp
                        if (expiry != null) {
                            val delay = (expiry - System.currentTimeMillis()).coerceAtLeast(0L)
                            retentionScheduler?.scheduleTimer(fileId, delay)
                        }
                    }
                    if (_uiState.value.selectedFileForDetails?.id == fileId) {
                        _uiState.update { it.copy(selectedFileForDetails = updated) }
                    }
                    _uiState.update { it.copy(statusMessage = "Timer set to ${duration.label}.") }
                }
                is AppResult.Error -> {
                    _uiState.update { it.copy(errorMessage = result.message) }
                }
                AppResult.Loading -> Unit
            }
        }
    }

    fun prepareMoveFile(file: FileItem) {
        viewModelScope.launch {
            val folders = folderRepository.getAllFoldersWithPaths()
            _uiState.update {
                it.copy(
                    movingFile = file,
                    allFolders = folders,
                    selectedFileForDetails = null
                )
            }
        }
    }

    fun cancelMoveFile() {
        _uiState.update { it.copy(movingFile = null) }
    }

    fun confirmMoveFile(targetFolderId: Long) {
        val file = _uiState.value.movingFile ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(movingFile = null, errorMessage = null) }
            when (val result = fileRepository.moveFileToFolder(file.id, targetFolderId)) {
                is AppResult.Success -> {
                    _uiState.update {
                        it.copy(statusMessage = "Moved '${result.data.storedName}' to ${result.data.folderPath}.")
                    }
                }
                is AppResult.Error -> {
                    _uiState.update { it.copy(errorMessage = result.message) }
                }
                AppResult.Loading -> Unit
            }
        }
    }

    fun dismissStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun prepareFolderDeletion(folder: FolderItem) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(isPreparingFolderDeletion = true, errorMessage = null)
            }
            when (val result = folderRepository.previewFolderDeletion(folder.id)) {
                is AppResult.Success -> {
                    _uiState.update {
                        it.copy(
                            pendingFolderDeletion = PendingFolderDeletion(folder, result.data),
                            isPreparingFolderDeletion = false
                        )
                    }
                }
                is AppResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isPreparingFolderDeletion = false,
                            errorMessage = result.message
                        )
                    }
                }
                AppResult.Loading -> {
                    _uiState.update { it.copy(isPreparingFolderDeletion = false) }
                }
            }
        }
    }

    fun cancelFolderDeletion() {
        _uiState.update { it.copy(pendingFolderDeletion = null) }
    }

    fun confirmFolderDeletion() {
        val pending = _uiState.value.pendingFolderDeletion ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isDeletingFolder = true, errorMessage = null) }
            when (val result = fileRepository.moveFolderToRecycleBin(pending.folder.id, pending.summary)) {
                is AppResult.Success -> {
                    retentionScheduler?.scheduleRecycleBinFolderPurge(result.data.id)
                    _uiState.update {
                        it.copy(
                            pendingFolderDeletion = null,
                            isDeletingFolder = false,
                            statusMessage = "Folder '${result.data.name}' moved to Recycle Bin. Will be permanently deleted in 30 days."
                        )
                    }
                }
                is AppResult.Error -> {
                    _uiState.update {
                        it.copy(
                            pendingFolderDeletion = null,
                            isDeletingFolder = false,
                            errorMessage = result.message
                        )
                    }
                }
                AppResult.Loading -> {
                    _uiState.update {
                        it.copy(pendingFolderDeletion = null, isDeletingFolder = false)
                    }
                }
            }
        }
    }

    fun dismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    private fun filterFolders(list: List<FolderItem>, query: String): List<FolderItem> {
        if (query.isBlank()) return list
        return list.filter { it.name.contains(query, ignoreCase = true) }
    }

    private fun filterFiles(list: List<FileItem>, query: String): List<FileItem> {
        if (query.isBlank()) return list
        return list.filter { it.storedName.contains(query, ignoreCase = true) || it.extension.contains(query, ignoreCase = true) }
    }

    private fun folderDeletionMessage(outcome: FolderDeletionOutcome): String {
        val summary = if (outcome.folderDeleted && outcome.failedItemCount == 0) {
            "Folder deleted."
        } else {
            "Deleted ${outcome.deletedFileCount} files and ${outcome.deletedFolderCount} folders. " +
                "Some items could not be removed; the remaining storage and records were preserved."
        }
        return if (outcome.analysisCleanupFailed) {
            "$summary Analysis data cleanup will be retried."
        } else {
            summary
        }
    }
}
