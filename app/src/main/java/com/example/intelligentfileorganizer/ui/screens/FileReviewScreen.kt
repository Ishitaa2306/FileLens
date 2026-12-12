package com.example.intelligentfileorganizer.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.intelligentfileorganizer.R
import com.example.intelligentfileorganizer.ui.components.AppTopBar
import com.example.intelligentfileorganizer.ui.components.EditorialCard
import com.example.intelligentfileorganizer.ui.components.FileInfoCard
import com.example.intelligentfileorganizer.ui.components.PrimaryActionButton
import com.example.intelligentfileorganizer.ui.components.SecondaryActionButton
import com.example.intelligentfileorganizer.ui.theme.Spacing
import com.example.intelligentfileorganizer.viewmodel.FileReviewViewModel
import com.example.intelligentfileorganizer.viewmodel.OcrUiState

@Composable
fun FileReviewScreen(
    viewModel: FileReviewViewModel,
    onCancel: () -> Unit,
    onProceedToFolderSelect: (finalFileName: String) -> Unit,
    onPreviewOriginal: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val metadata = uiState.metadata

    Scaffold(
        topBar = {
            AppTopBar(
                title = stringResource(R.string.file_review_title),
                canNavigateBack = true,
                onNavigateBack = onCancel
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        if (metadata != null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .navigationBarsPadding()
                    .padding(Spacing.lg)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.lg)
            ) {
                FileInfoCard(
                    fileName = metadata.displayName,
                    mimeType = metadata.mimeType,
                    extension = metadata.extension,
                    sizeBytes = metadata.sizeBytes,
                    previewUri = metadata.uri,
                    pdfThumbnailBitmap = uiState.pdfThumbnail
                )

                SecondaryActionButton(
                    text = "Preview Original File",
                    icon = Icons.Outlined.Visibility,
                    onClick = onPreviewOriginal,
                    modifier = Modifier.fillMaxWidth()
                )

                EditorialCard {
                    Text(
                        text = "Rename File (Optional)",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(Spacing.sm))
                    OutlinedTextField(
                        value = uiState.editableNameWithoutExtension,
                        onValueChange = { viewModel.onNameChanged(it) },
                        label = { Text("Filename") },
                        suffix = {
                            if (uiState.extension.isNotEmpty()) {
                                Text(".${uiState.extension}", color = MaterialTheme.colorScheme.primary)
                            }
                        },
                        isError = uiState.errorMessage != null,
                        supportingText = {
                            if (uiState.errorMessage != null) {
                                Text(uiState.errorMessage ?: "")
                            } else if (uiState.extension.isNotEmpty()) {
                                Text("Extension .${uiState.extension} is preserved automatically")
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.background,
                            unfocusedContainerColor = MaterialTheme.colorScheme.background,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                ExtractedTextCard(
                    ocrUiState = uiState.ocrUiState,
                    onCancel = viewModel::cancelOcr,
                    onRetry = { viewModel.setIncomingMetadata(metadata) }
                )

                Spacer(modifier = Modifier.weight(1f, fill = false))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md)
                ) {
                    SecondaryActionButton(
                        text = "Cancel",
                        onClick = onCancel,
                        modifier = Modifier.weight(1f)
                    )

                    PrimaryActionButton(
                        text = "Choose Folder",
                        icon = Icons.Outlined.FolderOpen,
                        onClick = {
                            val finalName = viewModel.getFinalFileName()
                            onProceedToFolderSelect(finalName)
                        },
                        enabled = uiState.editableNameWithoutExtension.isNotBlank(),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun ExtractedTextCard(
    ocrUiState: OcrUiState,
    onCancel: () -> Unit,
    onRetry: () -> Unit
) {
    when (val state = ocrUiState) {
        is OcrUiState.Idle -> Unit
        is OcrUiState.Processing -> {
            EditorialCard {
                Text(
                    text = stringResource(R.string.ocr_section_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = state.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                SecondaryActionButton(
                    text = stringResource(R.string.ocr_cancel),
                    onClick = onCancel
                )
            }
        }

        is OcrUiState.Success -> {
            EditorialCard {
                Text(
                    text = stringResource(R.string.ocr_section_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "${state.characterCount} characters · ${state.source.name.lowercase().replace('_', ' ')}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TruncationNotice(
                    truncated = state.truncated,
                    truncatedByPageLimit = state.truncatedByPageLimit,
                    truncatedByCharacterLimit = state.truncatedByCharacterLimit,
                    pageCount = state.pageCount
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = state.text,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 220.dp)
                        .verticalScroll(rememberScrollState())
                        .background(
                            color = MaterialTheme.colorScheme.background,
                            shape = RoundedCornerShape(10.dp)
                        )
                        .padding(12.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        is OcrUiState.Empty -> {
            EditorialCard {
                Text(
                    text = stringResource(R.string.ocr_section_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = state.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TruncationNotice(
                    truncated = state.truncated,
                    truncatedByPageLimit = state.truncatedByPageLimit,
                    truncatedByCharacterLimit = state.truncatedByCharacterLimit,
                    pageCount = state.pageCount
                )
            }
        }

        is OcrUiState.Error -> {
            EditorialCard(
                containerColor = MaterialTheme.colorScheme.errorContainer,
                borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
            ) {
                Text(
                    text = stringResource(R.string.ocr_section_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.error
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = state.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(12.dp))
                PrimaryActionButton(
                    text = stringResource(R.string.ocr_retry),
                    onClick = onRetry
                )
            }
        }
    }
}

@Composable
private fun TruncationNotice(
    truncated: Boolean,
    truncatedByPageLimit: Boolean,
    truncatedByCharacterLimit: Boolean,
    pageCount: Int
) {
    if (!truncated) return

    Spacer(modifier = Modifier.height(6.dp))
    val noticeStyle = MaterialTheme.typography.bodySmall
    val noticeColor = MaterialTheme.colorScheme.primary
    if (truncatedByPageLimit) {
        Text(
            text = stringResource(R.string.ocr_page_truncated_notice, pageCount),
            style = noticeStyle,
            color = noticeColor
        )
    }
    if (truncatedByCharacterLimit) {
        Text(
            text = stringResource(R.string.ocr_character_truncated_notice),
            style = noticeStyle,
            color = noticeColor
        )
    }
    if (!truncatedByPageLimit && !truncatedByCharacterLimit) {
        Text(
            text = stringResource(R.string.ocr_truncated_fallback_notice),
            style = noticeStyle,
            color = noticeColor
        )
    }
}
