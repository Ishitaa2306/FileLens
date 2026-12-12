package com.example.intelligentfileorganizer.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.intelligentfileorganizer.R
import com.example.intelligentfileorganizer.domain.analyzer.DocumentAnalysisResult
import com.example.intelligentfileorganizer.domain.model.FileItem
import com.example.intelligentfileorganizer.storage.IncomingMetadata
import com.example.intelligentfileorganizer.ui.components.AppTopBar
import com.example.intelligentfileorganizer.ui.components.CreateFolderDialog
import com.example.intelligentfileorganizer.ui.components.EmptyStatePanel
import com.example.intelligentfileorganizer.ui.components.FolderItemView
import com.example.intelligentfileorganizer.ui.components.LoadingIndicator
import com.example.intelligentfileorganizer.ui.components.PrimaryActionButton
import com.example.intelligentfileorganizer.ui.components.SecondaryActionButton
import com.example.intelligentfileorganizer.ui.components.SectionHeader
import com.example.intelligentfileorganizer.ui.theme.Spacing
import com.example.intelligentfileorganizer.viewmodel.FolderViewModel

@Composable
fun FolderSelectionScreen(
    viewModel: FolderViewModel,
    incomingMetadata: IncomingMetadata,
    desiredFileName: String,
    extractionResult: DocumentAnalysisResult?,
    onNavigateBack: () -> Unit,
    onSaveSuccess: (FileItem, folderPath: String, analysisWarning: String?) -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showCreateDialog by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.savedFile) {
        val saved = uiState.savedFile
        if (saved != null) {
            val path = uiState.breadcrumbPath
            val warning = uiState.analysisWarning
            viewModel.clearSavedFile()
            onSaveSuccess(saved, path, warning)
        }
    }

    LaunchedEffect(uiState.errorMessage) {
        val err = uiState.errorMessage
        if (err != null) {
            snackbarHostState.showSnackbar(err)
            viewModel.dismissError()
        }
    }

    if (showCreateDialog) {
        val isSubfolder = uiState.currentFolder != null
        CreateFolderDialog(
            title = if (isSubfolder) "New Subfolder in ${uiState.currentFolder?.name}" else "New Folder",
            placeholder = if (isSubfolder) "e.g. Cloud Computing, Invoices" else "e.g. Education, Personal, Work",
            onDismiss = { showCreateDialog = false },
            onConfirm = { name ->
                showCreateDialog = false
                viewModel.createFolder(name)
            }
        )
    }

    Scaffold(
        topBar = {
            AppTopBar(
                title = stringResource(R.string.select_destination),
                subtitle = desiredFileName,
                canNavigateBack = true,
                onNavigateBack = {
                    if (!viewModel.navigateUp()) {
                        onNavigateBack()
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 0.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.navigationBarsPadding()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(Spacing.lg),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.md)
                    ) {
                        SecondaryActionButton(
                            text = if (uiState.currentFolder == null) "New Folder" else "New Subfolder",
                            icon = Icons.Outlined.CreateNewFolder,
                            onClick = { showCreateDialog = true },
                            modifier = Modifier.weight(1f)
                        )

                        PrimaryActionButton(
                            text = "Save Here",
                            icon = Icons.Outlined.Save,
                            onClick = {
                                viewModel.saveFileToCurrentFolder(
                                    incomingMetadata,
                                    desiredFileName,
                                    extractionResult
                                )
                            },
                            enabled = uiState.currentFolder != null && !uiState.isSavingFile,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        if (uiState.isSavingFile) {
            LoadingIndicator(
                message = "Saving and analyzing '$desiredFileName'…",
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                contentPadding = PaddingValues(Spacing.lg),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                item {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = uiState.breadcrumbPath.replace(" / ", " › "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                        )
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(Spacing.xxs))
                    SectionHeader(
                        title = if (uiState.currentFolder == null) {
                            "Folders"
                        } else {
                            "Subfolders in ${uiState.currentFolder?.name}"
                        },
                        count = uiState.foldersList.size
                    )
                }

                if (uiState.foldersList.isEmpty()) {
                    item {
                        EmptyStatePanel(
                            icon = Icons.Outlined.Folder,
                            title = if (uiState.currentFolder == null) "No folders yet" else "No subfolders",
                            description = if (uiState.currentFolder == null) {
                                "Create a folder below to organize your document."
                            } else {
                                "Save directly inside '${uiState.currentFolder?.name}' or create a subfolder."
                            }
                        )
                    }
                } else {
                    items(uiState.foldersList, key = { it.id }) { folder ->
                        FolderItemView(
                            folder = folder,
                            onClick = { viewModel.openFolder(folder) }
                        )
                    }
                }
            }
        }
    }
}
