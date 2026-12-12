package com.example.intelligentfileorganizer.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.intelligentfileorganizer.data.repository.RecycledFolderItem
import com.example.intelligentfileorganizer.domain.model.FileItem
import com.example.intelligentfileorganizer.ui.components.AppTopBar
import com.example.intelligentfileorganizer.ui.components.EditorialCard
import com.example.intelligentfileorganizer.ui.components.EmptyStatePanel
import com.example.intelligentfileorganizer.ui.components.FileTypeIconBadge
import com.example.intelligentfileorganizer.ui.components.LoadingIndicator
import com.example.intelligentfileorganizer.ui.components.PrimaryActionButton
import com.example.intelligentfileorganizer.ui.components.SecondaryActionButton
import com.example.intelligentfileorganizer.ui.components.SectionHeader
import com.example.intelligentfileorganizer.ui.theme.Spacing
import com.example.intelligentfileorganizer.util.FileNameUtils
import com.example.intelligentfileorganizer.viewmodel.RecycleBinViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

@Composable
fun RecycleBinScreen(
    viewModel: RecycleBinViewModel,
    onNavigateBack: () -> Unit,
    onOpenFile: (FileItem) -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val recycledFiles by viewModel.recycledFiles.collectAsStateWithLifecycle()
    val recycledFolders by viewModel.recycledFolders.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.message) {
        uiState.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessages()
        }
    }
    LaunchedEffect(uiState.errorMessage) {
        uiState.errorMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessages()
        }
    }

    var fileToDeletePermanently by remember { mutableStateOf<FileItem?>(null) }
    var folderToDeletePermanently by remember { mutableStateOf<RecycledFolderItem?>(null) }
    val totalCount = recycledFolders.size + recycledFiles.size

    Scaffold(
        topBar = {
            AppTopBar(
                title = "Recycle Bin",
                subtitle = if (totalCount > 0) {
                    "$totalCount item${if (totalCount == 1) "" else "s"} awaiting decision"
                } else null,
                canNavigateBack = false,
                onNavigateBack = onNavigateBack
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            if (uiState.isLoading) {
                LoadingIndicator(
                    message = "Updating Recycle Bin…",
                    modifier = Modifier.align(Alignment.Center)
                )
            } else if (recycledFiles.isEmpty() && recycledFolders.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(Spacing.lg),
                    contentAlignment = Alignment.Center
                ) {
                    EmptyStatePanel(
                        icon = Icons.Outlined.DeleteOutline,
                        title = "Recycle Bin is empty",
                        description = "Deleted files and folders are kept here for 30 days before permanent removal."
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = Spacing.lg,
                        end = Spacing.lg,
                        top = Spacing.sm,
                        bottom = Spacing.xl
                    ),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md)
                ) {
                    if (recycledFolders.isNotEmpty()) {
                        item {
                            SectionHeader(
                                title = "Folders",
                                count = recycledFolders.size
                            )
                        }
                        items(recycledFolders, key = { "folder_${it.id}" }) { folder ->
                            RecycledFolderCard(
                                folder = folder,
                                onRestore = { viewModel.restoreFolder(folder.id) },
                                onDeletePermanently = { folderToDeletePermanently = folder }
                            )
                        }
                    }

                    if (recycledFiles.isNotEmpty()) {
                        item {
                            if (recycledFolders.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(Spacing.xs))
                            }
                            SectionHeader(
                                title = "Files",
                                count = recycledFiles.size
                            )
                        }
                        items(recycledFiles, key = { "file_${it.id}" }) { file ->
                            RecycledFileCard(
                                file = file,
                                onOpen = { onOpenFile(file) },
                                onRestore = { viewModel.restoreFile(file.id) },
                                onDeletePermanently = { fileToDeletePermanently = file }
                            )
                        }
                    }
                }
            }
        }
    }

    fileToDeletePermanently?.let { target ->
        val displayName = FileNameUtils.displayFileName(
            storedName = target.storedName,
            originalName = target.originalName,
            mimeType = target.mimeType,
            extension = target.extension
        )
        AlertDialog(
            onDismissRequest = { fileToDeletePermanently = null },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(18.dp),
            icon = {
                Icon(
                    imageVector = Icons.Outlined.DeleteForever,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = {
                Text(
                    text = "Permanently delete?",
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Text(
                    text = "“$displayName” will be removed permanently. This cannot be undone.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.permanentlyDeleteFile(target.id)
                        fileToDeletePermanently = null
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("Delete Permanently")
                }
            },
            dismissButton = {
                TextButton(onClick = { fileToDeletePermanently = null }) {
                    Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    folderToDeletePermanently?.let { target ->
        AlertDialog(
            onDismissRequest = { folderToDeletePermanently = null },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(18.dp),
            icon = {
                Icon(
                    imageVector = Icons.Outlined.DeleteForever,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = {
                Text(
                    text = "Permanently delete folder?",
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Text(
                    text = "“${target.name}” and its ${target.totalFilesCount} file${if (target.totalFilesCount == 1) "" else "s"} will be removed permanently. This cannot be undone.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.permanentlyDeleteFolder(target.id)
                        folderToDeletePermanently = null
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("Delete Permanently")
                }
            },
            dismissButton = {
                TextButton(onClick = { folderToDeletePermanently = null }) {
                    Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }
}

@Composable
private fun RecycledFolderCard(
    folder: RecycledFolderItem,
    onRestore: () -> Unit,
    onDeletePermanently: () -> Unit
) {
    val dateFormat = remember { SimpleDateFormat("MMM d, yyyy · h:mm a", Locale.getDefault()) }
    val formattedDate = remember(folder.recycledAt) {
        dateFormat.format(Date(folder.recycledAt))
    }
    val daysRemaining = remember(folder.expiryTimestamp) {
        val diffMs = (folder.expiryTimestamp - System.currentTimeMillis()).coerceAtLeast(0L)
        TimeUnit.MILLISECONDS.toDays(diffMs).toInt()
    }
    val contentsSummary = buildList {
        if (folder.totalSubfoldersCount > 0) {
            add("${folder.totalSubfoldersCount} subfolder${if (folder.totalSubfoldersCount == 1) "" else "s"}")
        }
        add(
            when (folder.totalFilesCount) {
                0 -> "Empty"
                1 -> "1 file"
                else -> "${folder.totalFilesCount} files"
            }
        )
        if (folder.totalSizeBytes > 0L) {
            add(FileNameUtils.formatFileSize(folder.totalSizeBytes))
        }
    }.joinToString(" · ")

    EditorialCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(10.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Folder,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = folder.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "From ${folder.originalParentPath} · $contentsSummary",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Moved to bin on $formattedDate · Auto-deletes in $daysRemaining day${if (daysRemaining == 1) "" else "s"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
        ) {
            SecondaryActionButton(
                text = "Delete",
                icon = Icons.Outlined.DeleteForever,
                isDestructive = true,
                onClick = onDeletePermanently,
                modifier = Modifier.weight(1f)
            )
            PrimaryActionButton(
                text = "Restore",
                icon = Icons.Outlined.Restore,
                onClick = onRestore,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun RecycledFileCard(
    file: FileItem,
    onOpen: () -> Unit,
    onRestore: () -> Unit,
    onDeletePermanently: () -> Unit
) {
    val dateFormat = remember { SimpleDateFormat("MMM d, yyyy · h:mm a", Locale.getDefault()) }
    val formattedDate = remember(file.recycledAt) {
        file.recycledAt?.let { dateFormat.format(Date(it)) } ?: "Unknown"
    }
    val daysRemaining = remember(file.recycledAt, file.expiryTimestamp) {
        val thirtyDaysMs = TimeUnit.DAYS.toMillis(30)
        val purgeAt = file.expiryTimestamp ?: file.recycledAt?.plus(thirtyDaysMs)
        if (purgeAt != null) {
            val diffMs = (purgeAt - System.currentTimeMillis()).coerceAtLeast(0L)
            TimeUnit.MILLISECONDS.toDays(diffMs).toInt()
        } else 30
    }
    val displayName = FileNameUtils.displayFileName(
        storedName = file.storedName,
        originalName = file.originalName,
        mimeType = file.mimeType,
        extension = file.extension
    )

    EditorialCard(onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FileTypeIconBadge(
                mimeType = file.mimeType,
                fileName = displayName
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "From ${file.originalFolderPath.orEmpty().ifEmpty { "Root" }} · ${FileNameUtils.formatFileSize(file.sizeBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Moved to bin on $formattedDate · Auto-deletes in $daysRemaining day${if (daysRemaining == 1) "" else "s"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
        ) {
            SecondaryActionButton(
                text = "Delete",
                icon = Icons.Outlined.DeleteForever,
                isDestructive = true,
                onClick = onDeletePermanently,
                modifier = Modifier.weight(1f)
            )
            PrimaryActionButton(
                text = "Restore",
                icon = Icons.Outlined.Restore,
                onClick = onRestore,
                modifier = Modifier.weight(1f)
            )
        }
    }
}
