package com.example.intelligentfileorganizer.ui.screens

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle.Event
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.intelligentfileorganizer.R
import com.example.intelligentfileorganizer.domain.model.FileItem
import com.example.intelligentfileorganizer.domain.model.OrganizationActivity
import com.example.intelligentfileorganizer.storage.DownloadAccessManager
import com.example.intelligentfileorganizer.storage.SafStorageManager
import com.example.intelligentfileorganizer.ui.components.EditorialCard
import com.example.intelligentfileorganizer.ui.components.EmptyStatePanel
import com.example.intelligentfileorganizer.ui.components.FileDetailDialog
import com.example.intelligentfileorganizer.ui.components.FileDocumentRow
import com.example.intelligentfileorganizer.ui.components.LoadingIndicator
import com.example.intelligentfileorganizer.ui.components.PrimaryActionButton
import com.example.intelligentfileorganizer.ui.components.SecondaryActionButton
import com.example.intelligentfileorganizer.ui.components.SectionHeader
import com.example.intelligentfileorganizer.ui.components.StatusPill
import com.example.intelligentfileorganizer.ui.components.StatusTone
import com.example.intelligentfileorganizer.ui.theme.Spacing
import com.example.intelligentfileorganizer.util.FileNameUtils
import com.example.intelligentfileorganizer.util.MimeTypeUtils
import com.example.intelligentfileorganizer.viewmodel.HomeViewModel

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onNavigateToSetup: () -> Unit,
    onNavigateToBrowser: () -> Unit,
    onNavigateToHistory: () -> Unit,
    onNavigateToRecycleBin: () -> Unit = {},
    onOpenFile: (FileItem) -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val recentFiles by viewModel.recentFiles.collectAsStateWithLifecycle()
    val recentActivity by viewModel.recentActivity.collectAsStateWithLifecycle()
    val pendingReviews by viewModel.pendingReviews.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    var timerTargetFile by remember { mutableStateOf<FileItem?>(null) }
    var detailTargetFile by remember { mutableStateOf<FileItem?>(null) }
    var renamingFile by remember { mutableStateOf<FileItem?>(null) }
    var newFileName by remember { mutableStateOf("") }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.handleIncomingUri(uri, promptOnDuplicate = true) { organizedFile ->
                onOpenFile(organizedFile)
            }
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        viewModel.setDownloadMonitoringEnabled(true)
    }

    val storagePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.refreshStatus()
        }
        viewModel.setDownloadMonitoringEnabled(true)
    }

    val requestEnableMonitoring: () -> Unit = {
        if (!uiState.isAllFilesAccessGranted) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                try {
                    context.startActivity(DownloadAccessManager.settingsIntent(context))
                } catch (_: ActivityNotFoundException) {
                    viewModel.setDownloadMonitoringEnabled(true)
                }
            } else {
                storagePermissionLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
        } else if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.setDownloadMonitoringEnabled(true)
        }
    }

    var requestedNotifOnResume by remember { mutableStateOf(false) }

    LifecycleEventEffect(Event.ON_RESUME) {
        viewModel.refreshStatus()
        if (!requestedNotifOnResume &&
            uiState.isDownloadMonitoringEnabled &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestedNotifOnResume = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(uiState.successMessage) {
        val message = uiState.successMessage
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            viewModel.dismissSuccess()
        }
    }

    LaunchedEffect(uiState.errorMessage) {
        val err = uiState.errorMessage
        if (err != null) {
            snackbarHostState.showSnackbar(err)
            viewModel.dismissError()
        }
    }

    timerTargetFile?.let { target ->
        SetTimerDialog(
            currentDurationLabel = target.retentionDuration,
            onDismiss = { timerTargetFile = null },
            onConfirm = { duration ->
                viewModel.setFileRetentionTimer(target.id, duration)
                timerTargetFile = null
            }
        )
    }

    detailTargetFile?.let { target ->
        FileDetailDialog(
            file = target,
            onDismiss = { detailTargetFile = null },
            onOpenClicked = {
                detailTargetFile = null
                onOpenFile(target)
            },
            onSetTimerClicked = {
                timerTargetFile = target
            },
            onRenameClicked = {
                renamingFile = target
                newFileName = FileNameUtils.stripExtension(target.storedName)
            },
            onDeleteClicked = {
                viewModel.deleteFile(target.id)
            }
        )
    }

    renamingFile?.let { target ->
        AlertDialog(
            onDismissRequest = { renamingFile = null },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(18.dp),
            title = { Text("Rename File", style = MaterialTheme.typography.titleLarge) },
            text = {
                OutlinedTextField(
                    value = newFileName,
                    onValueChange = { newFileName = it },
                    label = { Text("Filename") },
                    suffix = {
                        if (target.extension.isNotEmpty()) {
                            Text(".${target.extension}")
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = newFileName.isNotBlank(),
                    onClick = {
                        viewModel.renameFile(target.id, newFileName)
                        renamingFile = null
                    },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingFile = null }) {
                    Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    Scaffold(
        topBar = {
            HomeEditorialHeader(
                onConfigureStorage = onNavigateToSetup
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        if (uiState.isLoading) {
            LoadingIndicator(
                message = "Analyzing and organizing on-device…",
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                contentPadding = PaddingValues(
                    start = Spacing.lg,
                    end = Spacing.lg,
                    top = Spacing.sm,
                    bottom = Spacing.xl
                ),
                verticalArrangement = Arrangement.spacedBy(Spacing.lg)
            ) {
                // B. Compact Storage Overview
                item {
                    StorageStatusCard(
                        isConfigured = uiState.isStorageConfigured,
                        storagePath = uiState.storagePath,
                        onConfigure = onNavigateToSetup
                    )
                }

                // C. Quick Actions
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.md)
                    ) {
                        PrimaryActionButton(
                            text = stringResource(R.string.import_file),
                            icon = Icons.Outlined.Add,
                            onClick = {
                                filePickerLauncher.launch(
                                    arrayOf(
                                        MimeTypeUtils.MIME_PDF,
                                        MimeTypeUtils.MIME_DOC,
                                        MimeTypeUtils.MIME_DOCX,
                                        MimeTypeUtils.MIME_XLS,
                                        MimeTypeUtils.MIME_XLSX,
                                        MimeTypeUtils.MIME_PPT,
                                        MimeTypeUtils.MIME_PPTX,
                                        MimeTypeUtils.MIME_JPEG,
                                        MimeTypeUtils.MIME_PNG,
                                        MimeTypeUtils.MIME_WEBP,
                                        MimeTypeUtils.MIME_TEXT,
                                        MimeTypeUtils.MIME_CSV,
                                        MimeTypeUtils.MIME_MARKDOWN
                                    )
                                )
                            },
                            modifier = Modifier.weight(1f)
                        )

                        SecondaryActionButton(
                            text = stringResource(R.string.browse_folders),
                            icon = Icons.Outlined.FolderOpen,
                            onClick = onNavigateToBrowser,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // D. Automatic Organization
                item {
                    AutomaticOrganizationSection(
                        hasDestination = uiState.isStorageConfigured,
                        hasAccess = uiState.isAllFilesAccessGranted,
                        isEnabled = uiState.isDownloadMonitoringEnabled,
                        isLoading = uiState.isLoading,
                        onEnable = requestEnableMonitoring,
                        onPause = { viewModel.setDownloadMonitoringEnabled(false) },
                        onScanNow = viewModel::scanDownloadsNow,
                        onSetup = onNavigateToSetup
                    )
                }

                // E. Newly Organized Files (shown only when real pending reviews exist)
                if (pendingReviews.isNotEmpty()) {
                    item {
                        PendingReviewsBanner(
                            pendingCount = pendingReviews.size,
                            onReviewClick = onNavigateToHistory
                        )
                    }
                }

                // F. Recently Saved Files
                item {
                    Spacer(modifier = Modifier.height(Spacing.xxs))
                    SectionHeader(
                        title = stringResource(R.string.recent_imports),
                        count = recentFiles.size,
                        actionLabel = if (recentFiles.isNotEmpty()) "Browse all" else null,
                        onActionClick = onNavigateToBrowser
                    )
                }

                if (recentFiles.isEmpty()) {
                    item {
                        EmptyStatePanel(
                            icon = Icons.Outlined.Description,
                            title = "No saved documents yet",
                            description = stringResource(R.string.no_recent_files)
                        )
                    }
                } else {
                    item {
                        EditorialCard(
                            contentPadding = PaddingValues(0.dp)
                        ) {
                            recentFiles.forEachIndexed { index, file ->
                                RecentFileItemRow(
                                    file = file,
                                    onClick = { onOpenFile(file) },
                                    onSetTimer = { timerTargetFile = file },
                                    onDetails = { detailTargetFile = file },
                                    onRename = {
                                        renamingFile = file
                                        newFileName = FileNameUtils.stripExtension(file.storedName)
                                    },
                                    onDelete = { viewModel.deleteFile(file.id) }
                                )
                                if (index < recentFiles.lastIndex) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(horizontal = Spacing.lg),
                                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
                                    )
                                }
                            }
                        }
                    }
                }

                // G. Organization History Shortcut
                item {
                    OrganizationHistoryShortcutCard(
                        recentActivity = recentActivity,
                        pendingCount = pendingReviews.size,
                        onClick = onNavigateToHistory
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeEditorialHeader(
    onConfigureStorage: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .padding(horizontal = Spacing.lg, vertical = Spacing.md)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.home_title),
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.home_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs)
            ) {
                StatusPill(
                    label = "Offline",
                    tone = StatusTone.NEUTRAL
                )
                IconButton(onClick = onConfigureStorage) {
                    Icon(
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = "Configure storage destination",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
        }
    }
}

@Composable
private fun StorageStatusCard(
    isConfigured: Boolean,
    storagePath: String?,
    onConfigure: () -> Unit
) {
    val rootDisplay = if (isConfigured) {
        if (!storagePath.isNullOrBlank()) {
            "$storagePath › ${SafStorageManager.ROOT_DIRECTORY_NAME}"
        } else {
            SafStorageManager.ROOT_DIRECTORY_NAME
        }
    } else {
        "No storage folder selected"
    }

    EditorialCard(
        contentPadding = PaddingValues(Spacing.lg),
        onClick = if (!isConfigured) onConfigure else null
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .background(
                            color = if (isConfigured) MaterialTheme.colorScheme.tertiaryContainer
                            else MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(9.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Storage,
                        contentDescription = null,
                        tint = if (isConfigured) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(19.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Storage Destination",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (isConfigured) "Persisted folder access active" else "Folder permission required",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.width(Spacing.sm))

            StatusPill(
                label = if (isConfigured) "Ready" else "Setup",
                tone = if (isConfigured) StatusTone.READY else StatusTone.WARNING,
                showDot = true
            )
        }

        Spacer(modifier = Modifier.height(Spacing.md))

        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = rootDisplay,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(Spacing.sm))
                Text(
                    text = if (isConfigured) "Change" else "Select",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onConfigure)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun AutomaticOrganizationSection(
    hasDestination: Boolean,
    hasAccess: Boolean,
    isEnabled: Boolean,
    isLoading: Boolean,
    onEnable: () -> Unit,
    onPause: () -> Unit,
    onScanNow: () -> Unit,
    onSetup: () -> Unit
) {
    EditorialCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .background(
                            color = if (isEnabled) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(9.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        tint = if (isEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(19.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "Automatic Organization",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(Spacing.sm))

            StatusPill(
                label = if (isEnabled) "Active" else "Paused",
                tone = if (isEnabled) StatusTone.READY else StatusTone.NEUTRAL,
                showDot = isEnabled
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = when {
                !hasDestination ->
                    "Select a Documents destination before enabling automatic Downloads monitoring."
                !hasAccess ->
                    "Grant shared-storage access in Android Settings to watch Downloads and sort supported documents locally."
                isEnabled ->
                    "Watching Downloads and document folders. New supported files are classified and filed on-device."
                else ->
                    "Monitoring is paused. Resume to automatically organize incoming Downloads."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
        ) {
            when {
                !hasDestination -> {
                    PrimaryActionButton(
                        text = "Configure Storage",
                        onClick = onSetup,
                        enabled = !isLoading,
                        modifier = Modifier.weight(1f)
                    )
                }
                isEnabled -> {
                    SecondaryActionButton(
                        text = "Pause",
                        icon = Icons.Outlined.Pause,
                        onClick = onPause,
                        enabled = !isLoading,
                        modifier = Modifier.weight(1f)
                    )
                }
                else -> {
                    PrimaryActionButton(
                        text = if (hasAccess) "Resume" else "Grant Access",
                        icon = Icons.Outlined.PlayArrow,
                        onClick = onEnable,
                        enabled = !isLoading,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (hasAccess && hasDestination) {
                SecondaryActionButton(
                    text = "Scan Now",
                    icon = Icons.Outlined.Refresh,
                    onClick = onScanNow,
                    enabled = !isLoading,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun PendingReviewsBanner(
    pendingCount: Int,
    onReviewClick: () -> Unit
) {
    EditorialCard(
        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
        onClick = onReviewClick
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                StatusPill(
                    label = "Newly Organized",
                    tone = StatusTone.ACCENT
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "$pendingCount file${if (pendingCount == 1) "" else "s"} awaiting confirmation",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Confirm assigned folders or move to another location.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(Spacing.md))
            SecondaryActionButton(
                text = "Review",
                onClick = onReviewClick
            )
        }
    }
}

@Composable
private fun OrganizationHistoryShortcutCard(
    recentActivity: List<OrganizationActivity>,
    pendingCount: Int,
    onClick: () -> Unit
) {
    val latest = recentActivity.firstOrNull()
    val summaryText = when {
        pendingCount > 0 -> "$pendingCount pending review · ${recentActivity.size} recent entries"
        latest != null -> "Latest: ${latest.fileName}"
        else -> "View automatic organization timeline and move files"
    }

    EditorialCard(onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.History,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Organization History",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = summaryText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = "Open Organization History",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun RecentFileItemRow(
    file: FileItem,
    onClick: () -> Unit,
    onSetTimer: () -> Unit,
    onDetails: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember(file.id) { mutableStateOf(false) }

    FileDocumentRow(
        file = file,
        onClick = onClick,
        trailingContent = {
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(
                        imageVector = Icons.Outlined.MoreVert,
                        contentDescription = "File options",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    DropdownMenuItem(
                        text = { Text("Open") },
                        leadingIcon = { Icon(Icons.Outlined.Visibility, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onClick()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Set Timer") },
                        leadingIcon = { Icon(Icons.Outlined.Schedule, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onSetTimer()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Details") },
                        leadingIcon = { Icon(Icons.Outlined.Info, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onDetails()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Rename") },
                        leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onRename()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = {
                            Icon(
                                Icons.Outlined.DeleteOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        }
                    )
                }
            }
        }
    )
}
