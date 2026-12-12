package com.example.intelligentfileorganizer.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.intelligentfileorganizer.domain.analysis.DocumentIntelligenceSnapshot
import com.example.intelligentfileorganizer.domain.analysis.FolderRecommendation
import com.example.intelligentfileorganizer.domain.model.FolderItem
import com.example.intelligentfileorganizer.ui.components.AppTopBar
import com.example.intelligentfileorganizer.ui.components.EditorialCard
import com.example.intelligentfileorganizer.ui.components.LoadingIndicator
import com.example.intelligentfileorganizer.ui.components.PrimaryActionButton
import com.example.intelligentfileorganizer.ui.components.SecondaryActionButton
import com.example.intelligentfileorganizer.ui.theme.Spacing
import com.example.intelligentfileorganizer.util.FileNameUtils
import com.example.intelligentfileorganizer.viewmodel.DocumentIntelligenceViewModel

@Composable
fun DocumentIntelligenceScreen(
    fileId: Long,
    viewModel: DocumentIntelligenceViewModel,
    onNavigateBack: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var pendingFolder by remember { mutableStateOf<FolderItem?>(null) }
    var pendingNewFolderName by remember { mutableStateOf<String?>(null) }
    var pendingParentFolderId by remember { mutableStateOf<Long?>(null) }
    var showFolderPicker by remember { mutableStateOf(false) }

    LaunchedEffect(fileId) { viewModel.load(fileId) }
    LaunchedEffect(uiState.errorMessage, uiState.actionMessage) {
        val message = uiState.errorMessage ?: uiState.actionMessage
        if (!message.isNullOrBlank()) {
            snackbarHostState.showSnackbar(message)
            viewModel.clearMessages()
        }
    }

    val snapshot = uiState.snapshot
    Scaffold(
        topBar = {
            AppTopBar(
                title = "Document Intelligence",
                canNavigateBack = true,
                onNavigateBack = onNavigateBack
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        when {
            uiState.isLoading && snapshot == null ->
                LoadingIndicator("Loading document analysis…", Modifier.fillMaxSize().padding(paddingValues))
            snapshot == null -> {
                Column(
                    modifier = Modifier.fillMaxSize().padding(paddingValues).padding(Spacing.xl),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = uiState.errorMessage ?: "Analysis is not available yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                    Spacer(Modifier.height(12.dp))
                    PrimaryActionButton(text = "Retry Analysis", onClick = viewModel::reanalyze)
                }
            }
            else -> {
                if (showFolderPicker) {
                    FolderDestinationDialog(
                        folders = snapshot.folders,
                        onDismiss = { showFolderPicker = false },
                        onSelect = { folder ->
                            showFolderPicker = false
                            pendingFolder = folder
                        }
                    )
                }
                if (pendingFolder != null || pendingNewFolderName != null) {
                    val destinationName = pendingFolder?.readablePath
                        ?.takeIf { it.isNotBlank() }
                        ?: pendingFolder?.name
                        ?: pendingNewFolderName.orEmpty()
                    val displayName = FileNameUtils.displayFileName(
                        storedName = snapshot.file.storedName,
                        originalName = snapshot.file.originalName,
                        mimeType = snapshot.file.mimeType,
                        extension = snapshot.file.extension
                    )
                    AlertDialog(
                        onDismissRequest = {
                            if (!uiState.isMoving) {
                                pendingFolder = null
                                pendingNewFolderName = null
                            }
                        },
                        containerColor = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(18.dp),
                        title = {
                            Text(
                                text = if (pendingFolder == null) "Create folder and move?" else "Move file?",
                                style = MaterialTheme.typography.titleLarge
                            )
                        },
                        text = {
                            Text(
                                text = "Move “$displayName” to “$destinationName”?",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        confirmButton = {
                            TextButton(
                                enabled = !uiState.isMoving,
                                onClick = {
                                    val folder = pendingFolder
                                    val newName = pendingNewFolderName
                                    if (folder != null) {
                                        viewModel.moveToFolder(folder.id)
                                    } else if (newName != null) {
                                        viewModel.createFolderAndMove(newName, pendingParentFolderId)
                                    }
                                    pendingFolder = null
                                    pendingNewFolderName = null
                                }
                            ) {
                                Text(if (uiState.isMoving) "Moving…" else "Confirm Move")
                            }
                        },
                        dismissButton = {
                            TextButton(
                                enabled = !uiState.isMoving,
                                onClick = {
                                    pendingFolder = null
                                    pendingNewFolderName = null
                                }
                            ) { Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    )
                }

                IntelligenceContent(
                    snapshot = snapshot,
                    isAnalyzing = uiState.isAnalyzing,
                    isMoving = uiState.isMoving,
                    modifier = Modifier.fillMaxSize().padding(paddingValues),
                    onReanalyze = viewModel::reanalyze,
                    onAcceptRecommendation = { recommendation ->
                        if (recommendation.isNewFolder) {
                            pendingNewFolderName = recommendation.folderName
                            pendingParentFolderId = snapshot.folders
                                .firstOrNull { it.id == snapshot.file.folderId }
                                ?.parentId
                        } else {
                            pendingFolder = snapshot.folders.firstOrNull {
                                it.id == recommendation.folderId
                            }
                        }
                    },
                    onRejectRecommendation = viewModel::rejectCurrentRecommendation,
                    onChooseAnotherFolder = { showFolderPicker = true },
                    onSkip = onNavigateBack
                )
            }
        }
    }
}

@Composable
private fun IntelligenceContent(
    snapshot: DocumentIntelligenceSnapshot,
    isAnalyzing: Boolean,
    isMoving: Boolean,
    modifier: Modifier,
    onReanalyze: () -> Unit,
    onAcceptRecommendation: (FolderRecommendation) -> Unit,
    onRejectRecommendation: () -> Unit,
    onChooseAnotherFolder: () -> Unit,
    onSkip: () -> Unit
) {
    val displayName = FileNameUtils.displayFileName(
        storedName = snapshot.file.storedName,
        originalName = snapshot.file.originalName,
        mimeType = snapshot.file.mimeType,
        extension = snapshot.file.extension
    )

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "${snapshot.extractedCharacterCount} extracted characters" +
                        (snapshot.extractionStatus?.let { " · ${it.lowercase().replace('_', ' ')}" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (isAnalyzing) {
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(
                            text = "Analyzing document and refreshing topics…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item {
            IntelligenceCard(title = "Subject Classification") {
                val classification = snapshot.classification
                if (classification == null) {
                    Text(
                        text = "No persisted classification is available.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        text = classification.label,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (classification.confidence > 0f) {
                            "${(classification.confidence * 100).toInt()}% confidence · ${classification.method}"
                        } else {
                            "Insufficient evidence · ${classification.method}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (classification.confidence > 0f) {
                        LinearProgressIndicator(
                            progress = { classification.confidence },
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    }
                    if (snapshot.classificationLabels.size > 1) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                        Text("Other relevant subjects", style = MaterialTheme.typography.labelLarge)
                        LabelChips(snapshot.classificationLabels.filterNot { it.isPrimary }.map { it.label })
                    }
                }
            }
        }

        item {
            IntelligenceCard(title = "Keywords and Phrases") {
                if (snapshot.keywords.isEmpty()) {
                    Text(
                        text = "No meaningful keywords were found.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LabelChips(snapshot.keywords.map { it.keyword })
                }
            }
        }

        item {
            IntelligenceCard(title = "Topics Across Your Documents") {
                if (snapshot.topics.isEmpty()) {
                    Text(
                        text = "There is not enough shared content across documents to discover a topic yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        text = "${snapshot.topics.size} recurring topic${if (snapshot.topics.size == 1) "" else "s"} found in the collection.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        items(snapshot.topics, key = { it.id }) { topic ->
            IntelligenceCard(title = topic.displayName) {
                if (topic.summaryWords.isNotBlank()) {
                    Text(
                        text = topic.summaryWords,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                topic.documents.forEach { document ->
                    Text(
                        text = "• ${document.storedName}${document.folderPath.takeIf { it.isNotBlank() }?.let { " — $it" }.orEmpty()}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        item {
            IntelligenceCard(title = "Folder Recommendation") {
                val recommendation = snapshot.recommendations?.primary
                if (recommendation == null) {
                    Text(
                        text = "No relevant destination could be recommended. Choose a folder or skip.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        text = if (recommendation.isNewFolder) {
                            "Create “${recommendation.folderName}”"
                        } else {
                            recommendation.folderPath.ifBlank { recommendation.folderName }
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${(recommendation.score * 100).toInt()}% relevance",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    recommendation.reasons.forEach { reason ->
                        Text(
                            text = "• $reason",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    snapshot.recommendations?.alternatives.orEmpty().forEach { alternative ->
                        Text(
                            text = "Alternative: ${if (alternative.isNewFolder) "Create ${alternative.folderName}" else alternative.folderPath} " +
                                "(${(alternative.score * 100).toInt()}%)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryActionButton(
                            text = if (recommendation.isNewFolder) "Create & Move" else "Accept & Move",
                            enabled = !isMoving,
                            onClick = { onAcceptRecommendation(recommendation) }
                        )
                        TextButton(
                            enabled = !isMoving && !recommendation.isNewFolder,
                            onClick = onRejectRecommendation
                        ) { Text("Reject", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
                SecondaryActionButton(
                    text = "Choose Another Folder",
                    enabled = !isMoving,
                    onClick = onChooseAnotherFolder,
                    modifier = Modifier.fillMaxWidth()
                )
                SecondaryActionButton(
                    text = "Skip for Now",
                    enabled = !isMoving,
                    onClick = onSkip,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        item {
            SecondaryActionButton(
                text = if (isAnalyzing) "Analyzing…" else "Reanalyze Document",
                enabled = !isAnalyzing && !isMoving,
                onClick = onReanalyze,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun IntelligenceCard(title: String, content: @Composable () -> Unit) {
    EditorialCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            content()
        }
    }
}

@Composable
private fun LabelChips(labels: List<String>) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        labels.forEach { label ->
            AssistChip(
                onClick = {},
                colors = AssistChipDefaults.assistChipColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    labelColor = MaterialTheme.colorScheme.onSurface
                ),
                border = null,
                label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            )
        }
    }
}

@Composable
private fun FolderDestinationDialog(
    folders: List<FolderItem>,
    onDismiss: () -> Unit,
    onSelect: (FolderItem) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(18.dp),
        title = { Text("Choose a destination", style = MaterialTheme.typography.titleLarge) },
        text = {
            if (folders.isEmpty()) {
                Text(
                    text = "Create a folder before moving this document.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().height(320.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(folders, key = { it.id }) { folder ->
                        TextButton(
                            onClick = { onSelect(folder) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Text(folder.name, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    folder.readablePath.ifBlank { folder.name },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
}
