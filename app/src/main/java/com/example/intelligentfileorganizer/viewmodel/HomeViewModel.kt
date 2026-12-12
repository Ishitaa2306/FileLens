package com.example.intelligentfileorganizer.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.intelligentfileorganizer.data.repository.AutomaticOrganizationRepository
import com.example.intelligentfileorganizer.data.repository.DownloadMonitoringController
import com.example.intelligentfileorganizer.data.repository.DuplicateDownloadStore
import com.example.intelligentfileorganizer.data.repository.DuplicateResolutionAction
import com.example.intelligentfileorganizer.data.repository.FileRepository
import com.example.intelligentfileorganizer.data.repository.FolderRepository
import com.example.intelligentfileorganizer.data.repository.PendingDuplicateDownload
import com.example.intelligentfileorganizer.data.repository.StorageRepository
import com.example.intelligentfileorganizer.domain.model.FileItem
import com.example.intelligentfileorganizer.domain.model.FolderItem
import com.example.intelligentfileorganizer.domain.model.OrganizationActivity
import com.example.intelligentfileorganizer.domain.model.RetentionDuration
import com.example.intelligentfileorganizer.retention.RetentionScheduler
import com.example.intelligentfileorganizer.storage.IncomingMetadata
import com.example.intelligentfileorganizer.util.AppResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PendingImportDuplicate(
    val uri: Uri,
    val metadata: IncomingMetadata,
    val existingFile: FileItem,
    val existingFolderPath: String
)

data class HomeUiState(
    val isStorageConfigured: Boolean = false,
    val storagePath: String? = null,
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
    private val downloadMonitoringController: DownloadMonitoringController,
    private val retentionScheduler: RetentionScheduler? = null,
    private val duplicateDownloadStore: DuplicateDownloadStore? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    val pendingDuplicateDownloads: StateFlow<List<PendingDuplicateDownload>> =
        duplicateDownloadStore?.pendingDuplicates
            ?: MutableStateFlow<List<PendingDuplicateDownload>>(emptyList()).asStateFlow()

    private val _pendingImportDuplicate = MutableStateFlow<PendingImportDuplicate?>(null)
    val pendingImportDuplicate: StateFlow<PendingImportDuplicate?> = _pendingImportDuplicate.asStateFlow()
    private var pendingImportOnOrganized: ((FileItem) -> Unit)? = null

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
            fileRepository.purgeExpiredRecycleBinFiles()
            downloadMonitoringController.resumeFromForeground()
            val config = storageRepository.getStorageConfig()
            val configured = storageRepository.verifyPermission()
            if (configured) {
                folderRepository.syncWithStorage()
            }
            val readableTree = com.example.intelligentfileorganizer.util.FileNameUtils.formatReadableTreeUri(config?.treeUri)
            _folderOptions.value = folderRepository.getAllFoldersWithPaths()
            _uiState.update {
                it.copy(
                    isStorageConfigured = configured,
                    storagePath = readableTree,
                    isAllFilesAccessGranted = downloadMonitoringController.hasDownloadAccess(),
                    isDownloadMonitoringEnabled = downloadMonitoringController.isEnabled()
                )
            }
        }
    }

    fun handleIncomingUri(
        uri: Uri,
        promptOnDuplicate: Boolean = false,
        onOrganized: ((FileItem) -> Unit)? = null
    ) {
        viewModelScope.launch {
            if (promptOnDuplicate) {
                val match = automaticOrganizationRepository.findDuplicateForIncomingUri(uri)
                if (match != null) {
                    val (metadata, existing) = match
                    val folderPath = folderRepository.getReadablePath(existing.folderId)
                    pendingImportOnOrganized = onOrganized
                    _pendingImportDuplicate.value = PendingImportDuplicate(
                        uri = uri,
                        metadata = metadata,
                        existingFile = existing,
                        existingFolderPath = folderPath
                    )
                    return@launch
                }
            }
            organizeIncomingUriInternal(uri, allowDuplicate = false, onOrganized = onOrganized)
        }
    }

    private suspend fun organizeIncomingUriInternal(
        uri: Uri,
        allowDuplicate: Boolean,
        onOrganized: ((FileItem) -> Unit)?
    ) {
        _uiState.update { it.copy(isLoading = true, successMessage = null, errorMessage = null) }
        when (val result = automaticOrganizationRepository.organizeIncomingUri(uri, allowDuplicate = allowDuplicate)) {
            is AppResult.Success -> {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        successMessage = "Moved to ${result.data.destinationFolderPath}."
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

    fun resolveImportDuplicate(
        action: DuplicateResolutionAction,
        onOpenExisting: (FileItem) -> Unit
    ) {
        val pending = _pendingImportDuplicate.value ?: return
        val callback = pendingImportOnOrganized
        _pendingImportDuplicate.value = null
        pendingImportOnOrganized = null

        when (action) {
            DuplicateResolutionAction.STILL_DOWNLOAD -> {
                viewModelScope.launch {
                    organizeIncomingUriInternal(pending.uri, allowDuplicate = true, onOrganized = callback)
                }
            }
            DuplicateResolutionAction.OPEN_EXISTING -> {
                onOpenExisting(pending.existingFile)
            }
            DuplicateResolutionAction.CANCEL -> Unit
        }
    }

    fun resolveDownloadDuplicate(
        duplicateId: String,
        action: DuplicateResolutionAction,
        onOpenExisting: (FileItem) -> Unit,
        onStillDownloaded: (FileItem) -> Unit = {}
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val result = automaticOrganizationRepository.resolvePendingDuplicate(duplicateId, action)) {
                is AppResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            successMessage = when (action) {
                                DuplicateResolutionAction.STILL_DOWNLOAD -> "File downloaded and moved to ${result.data?.folderPath.orEmpty()}."
                                DuplicateResolutionAction.CANCEL -> "Duplicate download cancelled."
                                DuplicateResolutionAction.OPEN_EXISTING -> null
                            }
                        )
                    }
                    val target = result.data
                    if (target != null) {
                        when (action) {
                            DuplicateResolutionAction.OPEN_EXISTING -> onOpenExisting(target)
                            DuplicateResolutionAction.STILL_DOWNLOAD -> onStillDownloaded(target)
                            DuplicateResolutionAction.CANCEL -> Unit
                        }
                    }
                }
                is AppResult.Error -> {
                    _uiState.update { it.copy(isLoading = false, errorMessage = result.message) }
                }
                AppResult.Loading -> {
                    _uiState.update { it.copy(isLoading = false) }
                }
            }
        }
    }

    fun promoteDuplicateToFront(duplicateId: String) {
        duplicateDownloadStore?.promoteToFront(duplicateId)
    }

    fun loadFileById(fileId: Long, onLoaded: (FileItem) -> Unit) {
        viewModelScope.launch {
            fileRepository.getFileById(fileId)?.let(onLoaded)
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
                    _uiState.update { it.copy(successMessage = "Timer set to ${duration.label}.") }
                }
                is AppResult.Error -> {
                    _uiState.update { it.copy(errorMessage = result.message) }
                }
                AppResult.Loading -> Unit
            }
        }
    }

    fun renameFile(fileId: Long, newName: String) {
        viewModelScope.launch {
            when (val result = fileRepository.renameFile(fileId, newName)) {
                is AppResult.Success -> {
                    _uiState.update { it.copy(successMessage = "Renamed to ${result.data.storedName}.") }
                }
                is AppResult.Error -> {
                    _uiState.update { it.copy(errorMessage = result.message) }
                }
                AppResult.Loading -> Unit
            }
        }
    }

    fun deleteFile(fileId: Long) {
        viewModelScope.launch {
            when (val result = fileRepository.moveToRecycleBin(fileId)) {
                is AppResult.Success -> {
                    retentionScheduler?.cancelTimer(fileId)
                    retentionScheduler?.scheduleRecycleBinPurge(fileId)
                    _uiState.update {
                        it.copy(successMessage = "Moved to Recycle Bin. Will be permanently deleted in 30 days.")
                    }
                }
                is AppResult.Error -> {
                    _uiState.update { it.copy(errorMessage = result.message) }
                }
                AppResult.Loading -> Unit
            }
        }
    }

    fun dismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun dismissSuccess() {
        _uiState.update { it.copy(successMessage = null) }
    }
}
