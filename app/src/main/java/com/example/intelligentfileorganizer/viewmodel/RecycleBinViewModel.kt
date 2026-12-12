package com.example.intelligentfileorganizer.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.intelligentfileorganizer.data.repository.FileRepository
import com.example.intelligentfileorganizer.data.repository.RecycledFolderItem
import com.example.intelligentfileorganizer.domain.model.FileItem
import com.example.intelligentfileorganizer.retention.RetentionScheduler
import com.example.intelligentfileorganizer.util.AppResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RecycleBinUiState(
    val isLoading: Boolean = false,
    val message: String? = null,
    val errorMessage: String? = null
)

class RecycleBinViewModel(
    private val fileRepository: FileRepository,
    private val retentionScheduler: RetentionScheduler? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(RecycleBinUiState())
    val uiState: StateFlow<RecycleBinUiState> = _uiState.asStateFlow()

    init {
        purgeExpired()
    }

    fun purgeExpired() {
        viewModelScope.launch {
            fileRepository.purgeExpiredRecycleBinFiles()
        }
    }

    val recycledFiles: StateFlow<List<FileItem>> = fileRepository.observeRecycleBinFiles()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val recycledFolders: StateFlow<List<RecycledFolderItem>> = fileRepository.observeRecycledFolders()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    fun restoreFile(fileId: Long) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            when (val result = fileRepository.restoreFromRecycleBin(fileId)) {
                is AppResult.Success -> {
                    retentionScheduler?.cancelRecycleBinPurge(fileId)
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            message = "Restored ${result.data.storedName}."
                        )
                    }
                }
                is AppResult.Error -> {
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = result.message)
                    }
                }
                else -> _uiState.update { it.copy(isLoading = false) }
            }
        }
    }

    fun permanentlyDeleteFile(fileId: Long) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            retentionScheduler?.cancelRecycleBinPurge(fileId)
            val deleted = fileRepository.deleteFile(fileId)
            _uiState.update {
                it.copy(
                    isLoading = false,
                    message = if (deleted) "Permanently deleted." else "Failed to delete file."
                )
            }
        }
    }

    fun restoreFolder(recycledFolderId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            when (val result = fileRepository.restoreFolderFromRecycleBin(recycledFolderId)) {
                is AppResult.Success -> {
                    retentionScheduler?.cancelRecycleBinFolderPurge(recycledFolderId)
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            message = "Restored folder '${result.data.name}'."
                        )
                    }
                }
                is AppResult.Error -> {
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = result.message)
                    }
                }
                else -> _uiState.update { it.copy(isLoading = false) }
            }
        }
    }

    fun permanentlyDeleteFolder(recycledFolderId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            retentionScheduler?.cancelRecycleBinFolderPurge(recycledFolderId)
            val deleted = fileRepository.permanentlyDeleteRecycledFolder(recycledFolderId)
            _uiState.update {
                it.copy(
                    isLoading = false,
                    message = if (deleted) "Folder permanently deleted." else "Failed to delete folder."
                )
            }
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(message = null, errorMessage = null) }
    }
}
