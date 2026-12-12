package com.example.intelligentfileorganizer.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.intelligentfileorganizer.domain.model.FileItem
import com.example.intelligentfileorganizer.util.FileNameUtils
import com.example.intelligentfileorganizer.util.MimeTypeUtils
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun FileDetailDialog(
    file: FileItem,
    onDismiss: () -> Unit,
    onOpenClicked: () -> Unit,
    onSetTimerClicked: (() -> Unit)? = null,
    onRenameClicked: () -> Unit,
    onDeleteClicked: () -> Unit
) {
    val dateFormat = SimpleDateFormat("MMM d, yyyy · h:mm a", Locale.getDefault())
    val formattedDate = dateFormat.format(Date(file.importedAt))
    val displayName = FileNameUtils.displayFileName(
        storedName = file.storedName,
        originalName = file.originalName,
        mimeType = file.mimeType,
        extension = file.extension
    )
    val retentionBadge = formatRetentionBadge(file)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(18.dp),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FileTypeIconBadge(
                    mimeType = file.mimeType,
                    fileName = displayName,
                    size = 44.dp
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = MimeTypeUtils.getReadableType(file.mimeType, file.extension),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                DetailRow(label = "Size", value = FileNameUtils.formatFileSize(file.sizeBytes))
                DetailRow(label = "MIME type", value = file.mimeType.ifBlank { "Unknown" })
                if (file.folderPath.isNotBlank()) {
                    DetailRow(label = "Folder", value = file.folderPath)
                }
                DetailRow(label = "Saved on", value = formattedDate)
                if (retentionBadge != null) {
                    DetailRow(
                        label = "Retention",
                        value = "${file.retentionDuration} (${retentionBadge.first})"
                    )
                }
                if (file.originalName.isNotBlank() && file.originalName != displayName) {
                    DetailRow(label = "Original name", value = file.originalName)
                }

                Spacer(modifier = Modifier.height(6.dp))

                PrimaryActionButton(
                    text = "Open in FileLens",
                    icon = Icons.Outlined.Visibility,
                    onClick = onOpenClicked,
                    modifier = Modifier.fillMaxWidth()
                )
                if (onSetTimerClicked != null) {
                    SecondaryActionButton(
                        text = "Set Timer",
                        icon = Icons.Outlined.Schedule,
                        onClick = {
                            onDismiss()
                            onSetTimerClicked()
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SecondaryActionButton(
                        text = "Rename",
                        icon = Icons.Outlined.Edit,
                        onClick = {
                            onDismiss()
                            onRenameClicked()
                        },
                        modifier = Modifier.weight(1f)
                    )
                    SecondaryActionButton(
                        text = "Delete",
                        icon = Icons.Outlined.DeleteOutline,
                        isDestructive = true,
                        onClick = {
                            onDismiss()
                            onDeleteClicked()
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
    }
}
