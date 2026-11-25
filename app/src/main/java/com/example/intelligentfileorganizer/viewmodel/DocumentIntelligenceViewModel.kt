package com.example.intelligentfileorganizer.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.intelligentfileorganizer.domain.analysis.DocumentIntelligenceRepository
import com.example.intelligentfileorganizer.domain.analysis.DocumentIntelligenceSnapshot
import com.example.intelligentfileorganizer.util.AppResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DocumentIntelligenceUiState(
    val isLoading: Boolean = true,
    val isAnalyzing: Boolean = false,
    val isMoving: Boolean = false,
    val snapshot: DocumentIntelligenceSnapshot? = null,
    val errorMessage: String? = null,
    val actionMessage: String? = null
)

class DocumentIntelligenceViewModel(
    private val repository: DocumentIntelligenceRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(DocumentIntelligenceUiState())
    val uiState: StateFlow<DocumentIntelligenceUiState> = _uiState.asStateFlow()
    private var currentFileId: Long? = null

    fun load(fileId: Long) {
        if (currentFileId == fileId && !_uiState.value.isLoading) return
        currentFileId = fileId
        viewModelScope.launch {
            _uiState.value = DocumentIntelligenceUiState(isLoading = true)
            when (val result = repository.getSnapshot(fileId)) {
                is AppResult.Success -> {
                    _uiState.update { it.copy(isLoading = false, snapshot = result.data) }
                    if (!result.data.isAnalyzed) analyze(fileId)
                }
                is AppResult.Error -> {
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = result.message)
                    }
                }
                AppResult.Loading -> _uiState.update { it.copy(isLoading = false) }
            }
        }
    }

    fun reanalyze() {
        val fileId = currentFileId ?: return
        analyze(fileId)
    }

    fun rejectCurrentRecommendation() {
        val snapshot = _uiState.value.snapshot ?: return
        val folderId = snapshot.recommendations?.primary?.folderId ?: return
        viewModelScope.launch {
            try {
                repository.recordRecommendationFeedback(snapshot.file.id, folderId, accepted = false)
                refreshSnapshot(snapshot.file.id, "Recommendation feedback saved.")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _uiState.update { it.copy(errorMessage = error.localizedMessage ?: "Feedback could not be saved.") }
            }
        }
    }

    fun moveToFolder(folderId: Long) {
        val snapshot = _uiState.value.snapshot ?: return
        if (_uiState.value.isMoving) return
        viewModelScope.launch {
            _uiState.update { it.copy(isMoving = true, errorMessage = null, actionMessage = null) }
            when (val result = repository.moveFileToFolder(snapshot.file.id, folderId)) {
                is AppResult.Success -> {
                    val feedbackWarning = try {
                        recordMoveFeedback(snapshot, folderId)
                        null
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        error.localizedMessage ?: "Recommendation feedback could not be saved."
                    }
                    refreshSnapshot(
                        snapshot.file.id,
                        if (feedbackWarning == null) {
                            "File moved to ${result.data.folderPath.ifBlank { "the selected folder" }}."
                        } else {
                            "File moved, but feedback was not saved: $feedbackWarning"
                        }
                    )
                }
                is AppResult.Error -> {
                    _uiState.update { it.copy(isMoving = false, errorMessage = result.message) }
                }
                AppResult.Loading -> _uiState.update {
                    it.copy(isMoving = false, errorMessage = "The file move did not complete.")
                }
            }
        }
    }

    fun createFolderAndMove(folderName: String, parentFolderId: Long?) {
        val snapshot = _uiState.value.snapshot ?: return
        if (_uiState.value.isMoving || folderName.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isMoving = true, errorMessage = null, actionMessage = null) }
            when (val result = repository.createFolderAndMove(snapshot.file.id, folderName.trim(), parentFolderId)) {
                is AppResult.Success -> {
                    val feedbackWarning = try {
                        recordMoveFeedback(snapshot, result.data.folderId)
                        null
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        error.localizedMessage ?: "Recommendation feedback could not be saved."
                    }
                    refreshSnapshot(
                        snapshot.file.id,
                        if (feedbackWarning == null) {
                            "File moved into ${result.data.folderPath}."
                        } else {
                            "File moved, but feedback was not saved: $feedbackWarning"
                        }
                    )
                }
                is AppResult.Error -> _uiState.update {
                    it.copy(isMoving = false, errorMessage = result.message)
                }
                AppResult.Loading -> _uiState.update {
                    it.copy(isMoving = false, errorMessage = "The folder could not be created.")
                }
            }
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, actionMessage = null) }
    }

    private fun analyze(fileId: Long) {
        if (_uiState.value.isAnalyzing) return
        viewModelScope.launch {
            _uiState.update { it.copy(isAnalyzing = true, isLoading = false, errorMessage = null) }
            when (val result = repository.analyzeFile(fileId)) {
                is AppResult.Success -> _uiState.update {
                    it.copy(isAnalyzing = false, snapshot = result.data, errorMessage = null)
                }
                is AppResult.Error -> _uiState.update {
                    it.copy(isAnalyzing = false, errorMessage = result.message)
                }
                AppResult.Loading -> _uiState.update { it.copy(isAnalyzing = false) }
            }
        }
    }

    private suspend fun recordMoveFeedback(
        snapshot: DocumentIntelligenceSnapshot,
        targetFolderId: Long
    ) {
        val recommendedFolderId = snapshot.recommendations?.primary?.folderId
        if (recommendedFolderId != null && recommendedFolderId != targetFolderId) {
            repository.recordRecommendationFeedback(
                snapshot.file.id,
                recommendedFolderId,
                accepted = false
            )
        }
        repository.recordRecommendationFeedback(
            snapshot.file.id,
            targetFolderId,
            accepted = true
        )
    }

    private suspend fun refreshSnapshot(fileId: Long, message: String) {
        when (val result = repository.getSnapshot(fileId)) {
            is AppResult.Success -> _uiState.update {
                it.copy(isLoading = false, isMoving = false, snapshot = result.data, actionMessage = message)
            }
            is AppResult.Error -> _uiState.update {
                it.copy(isLoading = false, isMoving = false, errorMessage = result.message)
            }
            AppResult.Loading -> _uiState.update { it.copy(isLoading = false, isMoving = false) }
        }
    }
}
