package com.example.intelligentfileorganizer.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.intelligentfileorganizer.data.repository.AutomaticOrganizationRepository
import com.example.intelligentfileorganizer.data.repository.DownloadMonitoringController
import com.example.intelligentfileorganizer.data.repository.FileRepository
import com.example.intelligentfileorganizer.data.repository.FolderRepository
import com.example.intelligentfileorganizer.data.repository.StorageRepository
import com.example.intelligentfileorganizer.domain.model.FileItem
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

data class HomeUiState(
    val isStorageConfigured: Boolean = false,
    val isLoading: Boolean = false,
    val isAllFilesAccessGranted: Boolean = false,
    val isDownloadMonitoringEnabled: Boolean = false,
    val successMessage: String? = null,
    val errorMessage: String? = null,
    val correctingActivity: OrganizationActivity? = null,
    val correctionTargetFolderId: Long? = null
)

class HomeViewModel(
    private val storageRepository: StorageRepository,
    private val fileRepository: FileRepository,
    private val automaticOrganizationRepository: AutomaticOrganizationRepository,
    private val folderRepository: FolderRepository,
    private val downloadMonitoringController: DownloadMonitoringController
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val _folderOptions = MutableStateFlow<List<FolderItem>>(emptyList())
    val folderOptions: StateFlow<List<FolderItem>> = _folderOptions.asStateFlow()

    val recentFiles: StateFlow<List<FileItem>> = fileRepository.observeRecentFiles(limit = 10)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val recentActivity: StateFlow<List<OrganizationActivity>> =
        automaticOrganizationRepository.observeRecentActivity()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList()
            )

    val pendingReviews: StateFlow<List<OrganizationActivity>> =
        automaticOrganizationRepository.observePendingReviews()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList()
            )

    private val _dismissedReviewIds = MutableStateFlow<Set<Long>>(emptySet())

    val currentPendingReview: StateFlow<OrganizationActivity?> =
        kotlinx.coroutines.flow.combine(pendingReviews, _dismissedReviewIds) { pending, dismissed ->
            pending.firstOrNull { it.id !in dismissed }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )

    init {
        refreshStatus()
    }

    fun refreshStatus() {
        viewModelScope.launch {
            downloadMonitoringController.resumeFromForeground()
            val configured = storageRepository.verifyPermission()
            _folderOptions.value = folderRepository.getAllFoldersWithPaths()
            _uiState.update {
                it.copy(
                    isStorageConfigured = configured,
                    isAllFilesAccessGranted = downloadMonitoringController.hasDownloadAccess(),
                    isDownloadMonitoringEnabled = downloadMonitoringController.isEnabled()
                )
            }
        }
    }

    fun handleIncomingUri(uri: Uri, onOrganized: ((com.example.intelligentfileorganizer.domain.model.FileItem) -> Unit)? = null) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, successMessage = null, errorMessage = null) }
            when (val result = automaticOrganizationRepository.organizeIncomingUri(uri)) {
                is AppResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            successMessage = "Organized in ${result.data.destinationFolderPath}."
                        )
                    }
                    val fileId = result.data.destinationFileId
                    if (fileId != null && onOrganized != null) {
                        val fileItem = fileRepository.getFileById(fileId)
                        if (fileItem != null) {
                            onOrganized(fileItem)
                        }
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

    fun setDownloadMonitoringOptedIn(optedIn: Boolean) {
        downloadMonitoringController.setMonitoringOptedIn(optedIn)
    }

    fun setDownloadMonitoringEnabled(enabled: Boolean) {
        if (enabled && !_uiState.value.isStorageConfigured) {
            _uiState.update {
                it.copy(errorMessage = "Choose a Documents destination before enabling Downloads monitoring.")
            }
            return
        }
        val updated = downloadMonitoringController.setEnabled(enabled)
        val hasDownloadAccess = downloadMonitoringController.hasDownloadAccess()
        _uiState.update {
            it.copy(
                isDownloadMonitoringEnabled = downloadMonitoringController.isEnabled(),
                errorMessage = if (updated) null else {
                    if (!hasDownloadAccess) {
                        "Grant shared-storage access in Android Settings before enabling Downloads monitoring."
                    } else {
                        "Android did not allow continuous Downloads monitoring to start. Periodic scans remain scheduled; reopen FileLens to retry."
                    }
                },
                successMessage = if (updated && enabled) {
                    "Downloads monitoring is on. Supported files are analyzed locally."
                } else if (updated) {
                    "Downloads monitoring is paused."
                } else {
                    it.successMessage
                }
            )
        }
    }

    fun scanDownloadsNow() {
        if (!_uiState.value.isStorageConfigured) {
            _uiState.update {
                it.copy(errorMessage = "Choose a Documents destination before scanning Downloads.")
            }
            return
        }
        downloadMonitoringController.enqueueManualDownloadScan()
        _uiState.update {
            it.copy(successMessage = "A bounded Downloads scan was queued to run on this device.")
        }
    }

    fun reanalyzeSavedFiles() {
        downloadMonitoringController.enqueueSavedFileReanalysis()
        _uiState.update {
            it.copy(successMessage = "Saved files were queued for offline reanalysis.")
        }
    }

    fun prepareCorrection(activity: OrganizationActivity) {
        viewModelScope.launch {
            _folderOptions.value = folderRepository.getAllFoldersWithPaths()
            _uiState.update {
                it.copy(
                    correctingActivity = activity,
                    correctionTargetFolderId = activity.destinationFolderId
                )
            }
        }
    }

    fun selectCorrectionDestination(folderId: Long) {
        _uiState.update { it.copy(correctionTargetFolderId = folderId) }
    }

    fun confirmCorrection() {
        val activityId = _uiState.value.correctingActivity?.id ?: return
        val targetId = _uiState.value.correctionTargetFolderId ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val result = automaticOrganizationRepository.correctDestination(activityId, targetId)) {
                is AppResult.Success -> _uiState.update {
                    it.copy(
                        isLoading = false,
                        correctingActivity = null,
                        correctionTargetFolderId = null,
                        successMessage = "File moved to ${result.data.destinationFolderPath}."
                    )
                }
                is AppResult.Error -> _uiState.update { it.copy(isLoading = false, errorMessage = result.message) }
                AppResult.Loading -> _uiState.update { it.copy(isLoading = false) }
            }
        }
    }

    fun dismissReview(activityId: Long) {
        _dismissedReviewIds.update { it + activityId }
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

    fun moveOrganization(activityId: Long, targetFolderId: Long) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val result = automaticOrganizationRepository.correctDestination(activityId, targetFolderId)) {
                is AppResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            successMessage = "File moved to ${result.data.destinationFolderPath}."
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

    fun cancelCorrection() {
        _uiState.update { it.copy(correctingActivity = null, correctionTargetFolderId = null) }
    }

    fun dismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun dismissSuccess() {
        _uiState.update { it.copy(successMessage = null) }
    }
}
