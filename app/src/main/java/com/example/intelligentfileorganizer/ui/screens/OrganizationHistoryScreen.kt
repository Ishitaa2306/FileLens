package com.example.intelligentfileorganizer.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle.Event
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.intelligentfileorganizer.domain.model.OrganizationActivity
import com.example.intelligentfileorganizer.domain.model.ReviewStatus
import com.example.intelligentfileorganizer.ui.components.AppTopBar
import com.example.intelligentfileorganizer.ui.components.EditorialCard
import com.example.intelligentfileorganizer.ui.components.EmptyStatePanel
import com.example.intelligentfileorganizer.ui.components.FolderPickerDialog
import com.example.intelligentfileorganizer.ui.components.LoadingIndicator
import com.example.intelligentfileorganizer.ui.components.PrimaryActionButton
import com.example.intelligentfileorganizer.ui.components.SecondaryActionButton
import com.example.intelligentfileorganizer.ui.components.StatusPill
import com.example.intelligentfileorganizer.ui.components.StatusTone
import com.example.intelligentfileorganizer.ui.theme.MutedSage
import com.example.intelligentfileorganizer.ui.theme.Spacing
import com.example.intelligentfileorganizer.util.FileNameUtils
import com.example.intelligentfileorganizer.viewmodel.OrganizationHistoryViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun OrganizationHistoryScreen(
    viewModel: OrganizationHistoryViewModel,
    onNavigateBack: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val folderOptions by viewModel.folderOptions.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LifecycleEventEffect(Event.ON_RESUME) {
        viewModel.loadFolders()
    }

    LaunchedEffect(uiState.successMessage) {
        uiState.successMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.dismissSuccess()
        }
    }

    LaunchedEffect(uiState.errorMessage) {
        uiState.errorMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.dismissError()
        }
    }

    uiState.movingActivity?.let { activity ->
        FolderPickerDialog(
            folders = folderOptions,
            currentFolderId = activity.destinationFolderId,
            onFolderSelected = { targetFolderId ->
                viewModel.moveOrganization(activity.id, targetFolderId)
            },
            onDismiss = { viewModel.dismissMove() }
        )
    }

    Scaffold(
        topBar = {
            val pendingCount = history.count { it.reviewStatus == ReviewStatus.PENDING }
            AppTopBar(
                title = "Organization History",
                subtitle = when {
                    history.isEmpty() -> null
                    pendingCount > 0 -> "$pendingCount pending review · ${history.size} total"
                    else -> "${history.size} organized document${if (history.size == 1) "" else "s"}"
                },
                canNavigateBack = false,
                onNavigateBack = onNavigateBack
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        if (uiState.isLoading) {
            LoadingIndicator(
                message = "Updating organization record…",
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
            )
        } else if (history.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(Spacing.lg),
                contentAlignment = Alignment.Center
            ) {
                EmptyStatePanel(
                    icon = Icons.Outlined.History,
                    title = "No organization history yet",
                    description = "Files sorted automatically or imported into FileLens will appear here in chronological order."
                )
            }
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
                verticalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                itemsIndexed(history, key = { _, item -> item.id }) { index, activity ->
                    TimelineActivityRow(
                        activity = activity,
                        isFirst = index == 0,
                        isLast = index == history.lastIndex,
                        onConfirm = { viewModel.confirmOrganization(activity.id) },
                        onMove = { viewModel.prepareMove(activity) }
                    )
                }
            }
        }
    }
}

@Composable
private fun TimelineActivityRow(
    activity: OrganizationActivity,
    isFirst: Boolean,
    isLast: Boolean,
    onConfirm: () -> Unit,
    onMove: () -> Unit
) {
    val isConfirmed = activity.reviewStatus == ReviewStatus.CONFIRMED
    val dotColor = if (isConfirmed) MutedSage else MaterialTheme.colorScheme.primary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
    ) {
        // Editorial timeline rail
        Column(
            modifier = Modifier
                .width(24.dp)
                .fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(22.dp)
                    .background(
                        if (isFirst) MaterialTheme.colorScheme.background
                        else MaterialTheme.colorScheme.outline
                    )
            )
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .background(dotColor, CircleShape)
            )
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .weight(1f)
                    .background(
                        if (isLast) MaterialTheme.colorScheme.background
                        else MaterialTheme.colorScheme.outline
                    )
            )
        }

        Spacer(modifier = Modifier.width(Spacing.sm))

        Box(
            modifier = Modifier
                .weight(1f)
                .padding(bottom = if (isLast) 0.dp else Spacing.md)
        ) {
            OrganizationHistoryItemCard(
                activity = activity,
                onConfirm = onConfirm,
                onMove = onMove
            )
        }
    }
}

@Composable
fun OrganizationHistoryItemCard(
    activity: OrganizationActivity,
    onConfirm: () -> Unit,
    onMove: () -> Unit
) {
    val dateFormat = remember { SimpleDateFormat("MMM d, yyyy · h:mm a", Locale.getDefault()) }
    val formattedDate = remember(activity.createdAt, activity.updatedAt) {
        val timestamp = if (activity.createdAt > 0L) activity.createdAt else activity.updatedAt
        dateFormat.format(Date(timestamp))
    }
    val displayName = FileNameUtils.displayFileName(storedName = activity.fileName)
    val destinationDisplay = activity.destinationFolderPath
        ?.replace(" / ", " › ")
        ?: "Unknown folder"
    val isPending = activity.reviewStatus == ReviewStatus.PENDING

    EditorialCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusPill(
                label = if (isPending) "Pending Review" else "Confirmed",
                tone = if (isPending) StatusTone.ACCENT else StatusTone.READY,
                showDot = true
            )
            Text(
                text = formattedDate,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = displayName,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(8.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Outlined.Folder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = if (activity.wasMoved) {
                    "New destination: $destinationDisplay"
                } else {
                    "Destination: $destinationDisplay"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (activity.wasMoved || !activity.detail.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            val infoText = buildList {
                if (activity.wasMoved) add("Destination updated by user")
                activity.detail?.takeIf { it.isNotBlank() }?.let { detail ->
                    if (!activity.wasMoved || detail != "Destination corrected by the user.") {
                        add(detail)
                    }
                }
            }.joinToString(" · ")
            if (infoText.isNotBlank()) {
                Text(
                    text = infoText,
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
            if (isPending) {
                PrimaryActionButton(
                    text = "Confirm",
                    icon = Icons.Outlined.Check,
                    onClick = onConfirm,
                    modifier = Modifier.weight(1f)
                )
            }
            SecondaryActionButton(
                text = if (isPending) "Move" else "Move to another folder",
                icon = Icons.AutoMirrored.Outlined.DriveFileMove,
                onClick = onMove,
                modifier = Modifier.weight(1f)
            )
        }
    }
}
