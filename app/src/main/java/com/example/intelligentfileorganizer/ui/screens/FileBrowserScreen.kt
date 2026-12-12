package com.example.intelligentfileorganizer.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle.Event
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.intelligentfileorganizer.domain.model.FileItem
import com.example.intelligentfileorganizer.domain.model.FolderItem
import com.example.intelligentfileorganizer.storage.SafStorageManager
import com.example.intelligentfileorganizer.ui.components.AppTopBar
import com.example.intelligentfileorganizer.ui.components.CreateFolderDialog
import com.example.intelligentfileorganizer.ui.components.EditorialCard
import com.example.intelligentfileorganizer.ui.components.EmptyStatePanel
import com.example.intelligentfileorganizer.ui.components.FileDetailDialog
import com.example.intelligentfileorganizer.ui.components.FileDocumentRow
import com.example.intelligentfileorganizer.ui.components.FolderItemView
import com.example.intelligentfileorganizer.ui.components.FolderPickerDialog
import com.example.intelligentfileorganizer.ui.components.LoadingIndicator
import com.example.intelligentfileorganizer.ui.components.SecondaryActionButton
import com.example.intelligentfileorganizer.ui.components.SectionHeader
import com.example.intelligentfileorganizer.ui.theme.Spacing
import com.example.intelligentfileorganizer.util.FileNameUtils
import com.example.intelligentfileorganizer.viewmodel.FileBrowserViewModel

@Composable
fun FileBrowserScreen(
    viewModel: FileBrowserViewModel,
    onNavigateBack: () -> Unit,
    onNavigateToSetup: () -> Unit = {},
    onOpenFile: (FileItem) -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var renamingFile by remember { mutableStateOf<FileItem?>(null) }
    var newFileName by remember { mutableStateOf("") }
    var renamingFolder by remember { mutableStateOf<FolderItem?>(null) }
    var newFolderName by remember { mutableStateOf("") }
    var timerTargetFile by remember { mutableStateOf<FileItem?>(null) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }

    BackHandler(enabled = uiState.currentFolder != null) {
        viewModel.navigateUp()
    }

    LifecycleEventEffect(Event.ON_RESUME) {
        viewModel.checkPermissionAndLoad()
    }

    LaunchedEffect(uiState.errorMessage) {
        val err = uiState.errorMessage
        if (err != null) {
            snackbarHostState.showSnackbar(err)
            viewModel.dismissError()
        }
    }

    LaunchedEffect(uiState.statusMessage) {
        val msg = uiState.statusMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.dismissStatusMessage()
        }
    }

    // File Detail Modal Dialog
    uiState.selectedFileForDetails?.let { selectedFile ->
        FileDetailDialog(
            file = selectedFile,
            onDismiss = { viewModel.selectFileForDetails(null) },
            onOpenClicked = {
                viewModel.selectFileForDetails(null)
                onOpenFile(selectedFile)
            },
            onSetTimerClicked = {
                timerTargetFile = selectedFile
            },
            onRenameClicked = {
                renamingFile = selectedFile
                newFileName = FileNameUtils.stripExtension(selectedFile.storedName)
            },
            onDeleteClicked = {
                viewModel.deleteFile(selectedFile.id)
            }
        )
    }

    // Set Retention Timer Dialog (accessible directly from 3-dot menu before opening)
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

    // Rename Folder Dialog
    renamingFolder?.let { targetFolder ->
        AlertDialog(
            onDismissRequest = { renamingFolder = null },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(18.dp),
            title = { Text("Rename Folder", style = MaterialTheme.typography.titleLarge) },
            text = {
                OutlinedTextField(
                    value = newFolderName,
                    onValueChange = { newFolderName = it },
                    label = { Text("Folder name") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = newFolderName.isNotBlank(),
                    onClick = {
                        viewModel.renameFolder(targetFolder.id, newFolderName)
                        renamingFolder = null
                    },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingFolder = null }) {
                    Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    // Move File Destination Picker
    uiState.movingFile?.let { movingFile ->
        FolderPickerDialog(
            folders = uiState.allFolders,
            currentFolderId = movingFile.folderId,
            onFolderSelected = { targetFolderId ->
                viewModel.confirmMoveFile(targetFolderId)
            },
            onDismiss = viewModel::cancelMoveFile
        )
    }

    // Create Folder Dialog
    if (showCreateFolderDialog) {
        val isSubfolder = uiState.currentFolder != null
        CreateFolderDialog(
            title = if (isSubfolder) "New Subfolder in ${uiState.currentFolder?.name}" else "New Folder",
            placeholder = if (isSubfolder) "e.g. Invoices, Semester 4" else "e.g. Work, Education, Personal",
            onDismiss = { showCreateFolderDialog = false },
            onConfirm = { name ->
                showCreateFolderDialog = false
                viewModel.createFolder(name)
            }
        )
    }

    // Folder Deletion Confirmation Dialog
    uiState.pendingFolderDeletion?.let { pending ->
        AlertDialog(
            onDismissRequest = {
                if (!uiState.isDeletingFolder) viewModel.cancelFolderDeletion()
            },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(18.dp),
            title = {
                Text(
                    text = "Delete “${pending.folder.name}”?",
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (pending.summary.fileCount == 0 && pending.summary.nestedFolderCount == 0) {
                        Text(
                            text = "This folder is empty.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = "Contains ${pending.summary.fileCount} file${if (pending.summary.fileCount == 1) "" else "s"} and " +
                                "${pending.summary.nestedFolderCount} nested folder${if (pending.summary.nestedFolderCount == 1) "" else "s"}.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        text = "The folder and its contents will be removed from your device storage and moved to Recycle Bin for 30 days.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !uiState.isDeletingFolder,
                    onClick = viewModel::confirmFolderDeletion,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text(if (uiState.isDeletingFolder) "Deleting…" else "Delete Folder")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !uiState.isDeletingFolder,
                    onClick = viewModel::cancelFolderDeletion
                ) {
                    Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    // Rename File Dialog
    if (renamingFile != null) {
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
                        if (renamingFile?.extension?.isNotEmpty() == true) {
                            Text(".${renamingFile?.extension}")
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val file = renamingFile
                        if (file != null && newFileName.isNotBlank()) {
                            viewModel.renameFile(file.id, newFileName)
                        }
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
            AppTopBar(
                title = uiState.currentFolder?.name ?: "Folders",
                subtitle = if (uiState.currentFolder != null) {
                    "${uiState.filteredSubfolders.size} folder${if (uiState.filteredSubfolders.size == 1) "" else "s"} · " +
                        "${uiState.filteredFiles.size} file${if (uiState.filteredFiles.size == 1) "" else "s"}"
                } else {
                    "Documents › Intelligent File Organizer"
                },
                canNavigateBack = uiState.currentFolder != null,
                onNavigateBack = {
                    if (!viewModel.navigateUp()) {
                        onNavigateBack()
                    }
                },
                actions = {
                    if (!uiState.isPermissionLost) {
                        IconButton(onClick = { showCreateFolderDialog = true }) {
                            Icon(
                                imageVector = Icons.Outlined.CreateNewFolder,
                                contentDescription = if (uiState.currentFolder == null) "New folder" else "New subfolder",
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        if (uiState.isLoading) {
            LoadingIndicator(
                message = "Loading folder contents…",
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
                verticalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                if (uiState.isPreparingFolderDeletion) {
                    item {
                        Text(
                            text = "Checking folder contents…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Permission Revocation Warning
                if (uiState.isPermissionLost) {
                    item {
                        EditorialCard(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.WarningAmber,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Storage Permission Revoked",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "Reselect your Documents folder to restore folder browsing.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                SecondaryActionButton(
                                    text = "Fix",
                                    onClick = onNavigateToSetup
                                )
                            }
                        }
                    }
                }

                // Breadcrumbs & Parent Navigation Bar
                item {
                    BreadcrumbBar(
                        path = uiState.breadcrumbPath,
                        canNavigateUp = uiState.currentFolder != null,
                        onNavigateUp = { viewModel.navigateUp() }
                    )
                }

                // Search Filter Bar
                item {
                    OutlinedTextField(
                        value = uiState.searchQuery,
                        onValueChange = viewModel::onSearchQueryChanged,
                        placeholder = {
                            Text(
                                text = "Search folders and files…",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Search,
                                contentDescription = "Search",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        trailingIcon = {
                            if (uiState.searchQuery.isNotEmpty()) {
                                IconButton(onClick = { viewModel.onSearchQueryChanged("") }) {
                                    Icon(
                                        imageVector = Icons.Outlined.Clear,
                                        contentDescription = "Clear search",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Subfolders Section
                if (uiState.filteredSubfolders.isNotEmpty()) {
                    item {
                        Spacer(modifier = Modifier.height(Spacing.xxs))
                        SectionHeader(
                            title = if (uiState.currentFolder == null) "Folders" else "Subfolders",
                            count = uiState.filteredSubfolders.size
                        )
                    }

                    items(uiState.filteredSubfolders, key = { "folder_${it.id}" }) { folder ->
                        val isSystemRecycleBin = folder.name.equals(
                            SafStorageManager.RECYCLE_BIN_FOLDER_NAME,
                            ignoreCase = true
                        )
                        FolderItemView(
                            folder = folder,
                            onClick = { viewModel.openFolder(folder) },
                            onRename = if (!isSystemRecycleBin) {
                                {
                                    renamingFolder = folder
                                    newFolderName = folder.name
                                }
                            } else null,
                            onDelete = if (!isSystemRecycleBin) {
                                { viewModel.prepareFolderDeletion(folder) }
                            } else null
                        )
                    }
                } else if (uiState.currentFolder == null && !uiState.isPermissionLost) {
                    item {
                        EmptyStatePanel(
                            icon = Icons.Outlined.Folder,
                            title = if (uiState.searchQuery.isNotEmpty()) {
                                "No matching folders"
                            } else {
                                "No folders created yet"
                            },
                            description = if (uiState.searchQuery.isNotEmpty()) {
                                "No folders match '${uiState.searchQuery}'."
                            } else {
                                "Create a folder or import a document to begin organizing."
                            },
                            actionLabel = if (uiState.searchQuery.isEmpty()) "New Folder" else null,
                            onAction = if (uiState.searchQuery.isEmpty()) {
                                { showCreateFolderDialog = true }
                            } else null
                        )
                    }
                }

                // Files Section (when inside a folder)
                if (uiState.currentFolder != null) {
                    item {
                        Spacer(modifier = Modifier.height(Spacing.xs))
                        SectionHeader(
                            title = "Files",
                            count = uiState.filteredFiles.size
                        )
                    }

                    if (uiState.filteredFiles.isEmpty()) {
                        item {
                            EmptyStatePanel(
                                icon = Icons.Outlined.FolderOpen,
                                title = if (uiState.searchQuery.isNotEmpty()) {
                                    "No matching files"
                                } else {
                                    "Folder is empty"
                                },
                                description = if (uiState.searchQuery.isNotEmpty()) {
                                    "No files match '${uiState.searchQuery}' in this folder."
                                } else {
                                    "Files moved or saved to '${uiState.currentFolder?.name}' will appear here."
                                }
                            )
                        }
                    } else {
                        item {
                            EditorialCard(contentPadding = PaddingValues(0.dp)) {
                                uiState.filteredFiles.forEachIndexed { index, file ->
                                    BrowserFileItemRow(
                                        file = file,
                                        onClick = { onOpenFile(file) },
                                        onSetTimer = { timerTargetFile = file },
                                        onDetails = { viewModel.selectFileForDetails(file) },
                                        onMove = { viewModel.prepareMoveFile(file) },
                                        onRename = {
                                            renamingFile = file
                                            newFileName = FileNameUtils.stripExtension(file.storedName)
                                        },
                                        onDelete = { viewModel.deleteFile(file.id) }
                                    )
                                    if (index < uiState.filteredFiles.lastIndex) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(horizontal = Spacing.lg),
                                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BreadcrumbBar(
    path: String,
    canNavigateUp: Boolean,
    onNavigateUp: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Outlined.FolderOpen,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = path.replace(" / ", " › "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (canNavigateUp) {
                Spacer(modifier = Modifier.width(8.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .clickable(onClick = onNavigateUp)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ArrowUpward,
                        contentDescription = "Parent folder",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "Up",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun BrowserFileItemRow(
    file: FileItem,
    onClick: () -> Unit,
    onSetTimer: () -> Unit,
    onDetails: () -> Unit,
    onMove: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember(file.id) { mutableStateOf(false) }

    FileDocumentRow(
        file = file,
        onClick = onClick,
        showFolder = false,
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
                        text = { Text("Move to folder") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Outlined.DriveFileMove, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onMove()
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
