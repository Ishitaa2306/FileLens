package com.example.intelligentfileorganizer.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.intelligentfileorganizer.data.repository.FileRepository
import com.example.intelligentfileorganizer.domain.model.FileItem
import com.example.intelligentfileorganizer.domain.model.RetentionDuration
import com.example.intelligentfileorganizer.retention.RetentionScheduler
import com.example.intelligentfileorganizer.util.AppResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FileViewerUiState(
    val fileItem: FileItem? = null,
    val isLoading: Boolean = false,
    val currentFileName: String = "",
    val currentDocumentUri: String = "",
    val currentMimeType: String = "",
    val message: String? = null,
    val errorMessage: String? = null
)

class FileViewerViewModel(
    private val fileRepository: FileRepository,
    private val retentionScheduler: RetentionScheduler
) : ViewModel() {

    private val _uiState = MutableStateFlow(FileViewerUiState())
    val uiState: StateFlow<FileViewerUiState> = _uiState.asStateFlow()

    private var currentFileId: Long? = null

    fun initialize(documentUri: String, initialFileName: String, mimeType: String, fileId: Long? = null) {
        _uiState.update {
            it.copy(
                currentDocumentUri = documentUri,
                currentFileName = initialFileName,
                currentMimeType = mimeType
            )
        }
        if (fileId != null && fileId > 0) {
            currentFileId = fileId
            observeFile(fileId)
        } else {
            // Lookup by documentUri or find in DB
            viewModelScope.launch {
                val byUri = fileRepository.observeFileByDocumentUri(documentUri)
                byUri.collectLatest { item ->
                    if (item != null) {
                        currentFileId = item.id
                        _uiState.update {
                            it.copy(
                                fileItem = item,
                                currentFileName = item.storedName,
                                currentDocumentUri = item.documentUri,
                                currentMimeType = item.mimeType
                            )
                        }
                    }
                }
            }
        }
    }

    private fun observeFile(fileId: Long) {
        viewModelScope.launch {
            fileRepository.observeFileById(fileId).collectLatest { item ->
                if (item != null) {
                    _uiState.update {
                        it.copy(
                            fileItem = item,
                            currentFileName = item.storedName,
                            currentDocumentUri = item.documentUri,
                            currentMimeType = item.mimeType
                        )
                    }
                }
            }
        }
    }

    fun setRetentionTimer(duration: RetentionDuration) {
        val id = currentFileId ?: _uiState.value.fileItem?.id ?: run {
            _uiState.update { it.copy(errorMessage = "Please wait until the document finishes saving.") }
            return
        }
        viewModelScope.launch {
            when (val result = fileRepository.setRetentionTimer(id, duration)) {
                is AppResult.Success -> {
                    val updated = result.data
                    _uiState.update { it.copy(fileItem = updated, message = "Timer set to ${duration.label}.") }
                    if (duration == RetentionDuration.FOREVER) {
                        retentionScheduler.cancelTimer(id)
                    } else {
                        val expiry = updated.expiryTimestamp
                        if (expiry != null) {
                            val delay = (expiry - System.currentTimeMillis()).coerceAtLeast(0L)
                            retentionScheduler.scheduleTimer(id, delay)
                        }
                    }
                }
                is AppResult.Error -> {
                    _uiState.update { it.copy(errorMessage = result.message) }
                }
                else -> Unit
            }
        }
    }

    fun renameFile(newName: String, onRenamed: (String) -> Unit) {
        val id = currentFileId ?: _uiState.value.fileItem?.id ?: run {
            _uiState.update { it.copy(errorMessage = "Please wait until the document finishes saving.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            when (val result = fileRepository.renameFile(id, newName)) {
                is AppResult.Success -> {
                    val updated = result.data
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            fileItem = updated,
                            currentFileName = updated.storedName,
                            currentDocumentUri = updated.documentUri,
                            message = "Renamed to ${updated.storedName}."
                        )
                    }
                    onRenamed(updated.storedName)
                }
                is AppResult.Error -> {
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = result.message)
                    }
                }
                else -> {
                    _uiState.update { it.copy(isLoading = false) }
                }
            }
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(message = null, errorMessage = null) }
    }
}
