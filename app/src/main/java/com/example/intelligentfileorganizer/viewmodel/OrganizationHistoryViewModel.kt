package com.example.intelligentfileorganizer.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.intelligentfileorganizer.data.repository.AutomaticOrganizationRepository
import com.example.intelligentfileorganizer.data.repository.FolderRepository
import com.example.intelligentfileorganizer.domain.model.FolderItem
import com.example.intelligentfileorganizer.domain.model.OrganizationActivity
import com.example.intelligentfileorganizer.util.AppResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class OrganizationHistoryUiState(
    val isLoading: Boolean = false,
    val successMessage: String? = null,
    val errorMessage: String? = null,
    val movingActivity: OrganizationActivity? = null
)

class OrganizationHistoryViewModel(
    private val automaticOrganizationRepository: AutomaticOrganizationRepository,
    private val folderRepository: FolderRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(OrganizationHistoryUiState())
    val uiState: StateFlow<OrganizationHistoryUiState> = _uiState.asStateFlow()

    val history: StateFlow<List<OrganizationActivity>> =
        automaticOrganizationRepository.observeHistory()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList()
            )

    private val _folderOptions = MutableStateFlow<List<FolderItem>>(emptyList())
    val folderOptions: StateFlow<List<FolderItem>> = _folderOptions.asStateFlow()

    init {
        loadFolders()
    }

    fun loadFolders() {
        viewModelScope.launch {
            _folderOptions.value = folderRepository.getAllFoldersWithPaths()
        }
    }

    fun confirmOrganization(activityId: Long) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val result = automaticOrganizationRepository.confirmOrganization(activityId)) {
                is AppResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            successMessage = "Organisation confirmed."
                        )
                    }
                }
                is AppResult.Error -> {
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = result.message)
                    }
                }
                AppResult.Loading -> {
                    _uiState.update { it.copy(isLoading = false) }
                }
            }
        }
    }

    fun prepareMove(activity: OrganizationActivity) {
        loadFolders()
        _uiState.update { it.copy(movingActivity = activity) }
    }

    fun dismissMove() {
        _uiState.update { it.copy(movingActivity = null) }
    }

    fun moveOrganization(activityId: Long, targetFolderId: Long) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, movingActivity = null, errorMessage = null) }
            when (val result = automaticOrganizationRepository.correctDestination(activityId, targetFolderId)) {
                is AppResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            successMessage = "Moved to ${result.data.destinationFolderPath}."
                        )
                    }
                }
                is AppResult.Error -> {
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = result.message)
                    }
                }
                AppResult.Loading -> {
                    _uiState.update { it.copy(isLoading = false) }
                }
            }
        }
    }

    fun dismissSuccess() {
        _uiState.update { it.copy(successMessage = null) }
    }

    fun dismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }
}
