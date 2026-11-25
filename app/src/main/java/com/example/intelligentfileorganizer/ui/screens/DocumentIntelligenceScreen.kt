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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.intelligentfileorganizer.domain.analysis.DocumentIntelligenceSnapshot
import com.example.intelligentfileorganizer.domain.analysis.FolderRecommendation
import com.example.intelligentfileorganizer.domain.model.FolderItem
import com.example.intelligentfileorganizer.ui.components.AppTopBar
import com.example.intelligentfileorganizer.ui.components.LoadingIndicator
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
                title = "Document intelligence",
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
                    modifier = Modifier.fillMaxSize().padding(paddingValues).padding(24.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        uiState.errorMessage ?: "Analysis is not available yet.",
                        color = MaterialTheme.colorScheme.error
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = viewModel::reanalyze) { Text("Retry analysis") }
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
                    AlertDialog(
                        onDismissRequest = {
                            if (!uiState.isMoving) {
                                pendingFolder = null
                                pendingNewFolderName = null
                            }
                        },
                        title = {
                            Text(if (pendingFolder == null) "Create folder and move?" else "Move file?")
                        },
                        text = {
                            Text(
                                "Move “${snapshot.file.storedName}” to “$destinationName”? " +
                                    "The file will move only after you confirm."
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
                                Text(if (uiState.isMoving) "Moving…" else "Confirm move")
                            }
                        },
                        dismissButton = {
                            TextButton(
                                enabled = !uiState.isMoving,
                                onClick = {
                                    pendingFolder = null
                                    pendingNewFolderName = null
                                }
                            ) { Text("Cancel") }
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
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    snapshot.file.storedName,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "${snapshot.extractedCharacterCount} extracted characters" +
                        (snapshot.extractionStatus?.let { " • ${it.lowercase().replace('_', ' ')}" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (isAnalyzing) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(modifier = Modifier.width(20.dp).height(20.dp), strokeWidth = 2.dp)
                        Text("Analyzing the document and refreshing collection topics…")
                    }
                }
            }
        }

        item {
            IntelligenceCard(title = "Subject classification") {
                val classification = snapshot.classification
                if (classification == null) {
                    Text("No persisted classification is available.")
                } else {
                    Text(
                        classification.label,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        if (classification.confidence > 0f) {
                            "${(classification.confidence * 100).toInt()}% confidence • ${classification.method}"
                        } else {
                            "Insufficient evidence • ${classification.method}"
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (classification.confidence > 0f) {
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { classification.confidence },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (snapshot.classificationLabels.size > 1) {
                        HorizontalDivider()
                        Text("Other relevant subjects", style = MaterialTheme.typography.labelLarge)
                        LabelChips(snapshot.classificationLabels.filterNot { it.isPrimary }.map { it.label })
                    }
                }
            }
        }

        item {
            IntelligenceCard(title = "Keywords and phrases") {
                if (snapshot.keywords.isEmpty()) {
                    Text("No meaningful keywords were found.")
                } else {
                    LabelChips(snapshot.keywords.map { it.keyword })
                }
            }
        }

        item {
            IntelligenceCard(title = "Topics across your documents") {
                if (snapshot.topics.isEmpty()) {
                    Text("There is not enough shared content across documents to discover a topic yet.")
                } else {
                    Text("${snapshot.topics.size} recurring topic${if (snapshot.topics.size == 1) "" else "s"} found in the collection.")
                }
            }
        }
        items(snapshot.topics, key = { it.id }) { topic ->
            IntelligenceCard(title = topic.displayName) {
                if (topic.summaryWords.isNotBlank()) {
                    Text(topic.summaryWords, style = MaterialTheme.typography.bodySmall)
                }
                topic.documents.forEach { document ->
                    Text(
                        "• ${document.storedName}${document.folderPath.takeIf { it.isNotBlank() }?.let { " — $it" }.orEmpty()}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }

        item {
            IntelligenceCard(title = "Folder recommendation") {
                val recommendation = snapshot.recommendations?.primary
                if (recommendation == null) {
                    Text("No relevant destination could be recommended. Choose a folder or skip.")
                } else {
                    Text(
                        if (recommendation.isNewFolder) {
                            "Create “${recommendation.folderName}”"
                        } else {
                            recommendation.folderPath.ifBlank { recommendation.folderName }
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text("${(recommendation.score * 100).toInt()}% relevance")
                    recommendation.reasons.forEach { reason ->
                        Text("• $reason", style = MaterialTheme.typography.bodySmall)
                    }
                    snapshot.recommendations?.alternatives.orEmpty().forEach { alternative ->
                        Text(
                            "Alternative: ${if (alternative.isNewFolder) "Create ${alternative.folderName}" else alternative.folderPath} " +
                                "(${(alternative.score * 100).toInt()}%)",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = !isMoving,
                            onClick = { onAcceptRecommendation(recommendation) }
                        ) {
                            Text(if (recommendation.isNewFolder) "Create & move" else "Accept & move")
                        }
                        TextButton(
                            enabled = !isMoving && !recommendation.isNewFolder,
                            onClick = onRejectRecommendation
                        ) { Text("Reject") }
                    }
                }
                OutlinedButton(
                    enabled = !isMoving,
                    onClick = onChooseAnotherFolder,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Choose another folder") }
                OutlinedButton(
                    enabled = !isMoving,
                    onClick = onSkip,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Skip for now") }
            }
        }

        item {
            OutlinedButton(
                enabled = !isAnalyzing && !isMoving,
                onClick = onReanalyze,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (isAnalyzing) "Analyzing…" else "Reanalyze this document")
            }
        }
    }
}

@Composable
private fun IntelligenceCard(title: String, content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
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
            AssistChip(onClick = {}, label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) })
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
        title = { Text("Choose a destination") },
        text = {
            if (folders.isEmpty()) {
                Text("Create a folder before moving this document.")
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().height(360.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(folders, key = { it.id }) { folder ->
                        TextButton(
                            onClick = { onSelect(folder) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Text(folder.name, fontWeight = FontWeight.SemiBold)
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
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
