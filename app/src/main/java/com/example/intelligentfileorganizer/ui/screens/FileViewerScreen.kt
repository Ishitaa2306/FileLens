package com.example.intelligentfileorganizer.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import android.content.Intent
import android.print.PrintAttributes
import android.print.PrintManager
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.intelligentfileorganizer.domain.model.FileItem
import com.example.intelligentfileorganizer.domain.model.RetentionDuration
import com.example.intelligentfileorganizer.viewmodel.FileViewerViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FitScreen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.ui.draw.clip
import com.example.intelligentfileorganizer.ui.components.EditorialCard
import com.example.intelligentfileorganizer.ui.components.FileTypeIconBadge
import com.example.intelligentfileorganizer.ui.components.LoadingIndicator
import com.example.intelligentfileorganizer.ui.components.PrimaryActionButton
import com.example.intelligentfileorganizer.ui.components.SecondaryActionButton
import com.example.intelligentfileorganizer.ui.components.StatusPill
import com.example.intelligentfileorganizer.ui.components.StatusTone
import com.example.intelligentfileorganizer.ui.components.formatRetentionBadge
import com.example.intelligentfileorganizer.ui.theme.Spacing
import com.example.intelligentfileorganizer.util.FileNameUtils
import com.example.intelligentfileorganizer.util.MimeTypeUtils
import com.example.intelligentfileorganizer.storage.BoundedTextPreview
import com.example.intelligentfileorganizer.storage.FilePreviewKind
import com.example.intelligentfileorganizer.storage.OfficeDocumentLoader
import com.example.intelligentfileorganizer.storage.SpreadsheetSheetPreview
import com.example.intelligentfileorganizer.storage.SpreadsheetViewerSession
import com.example.intelligentfileorganizer.storage.ViewerContentLoader
import com.example.intelligentfileorganizer.storage.copyViewerUriToCache
import com.example.intelligentfileorganizer.storage.resolveFilePreviewKind
import com.example.intelligentfileorganizer.storage.viewerErrorMessage
import com.example.intelligentfileorganizer.ui.components.AppTopBar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.File
import java.io.FileNotFoundException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileViewerScreen(
    documentUri: String,
    fileName: String,
    mimeType: String,
    viewModel: FileViewerViewModel? = null,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val actualViewModel = viewModel ?: androidx.lifecycle.viewmodel.compose.viewModel(factory = com.example.intelligentfileorganizer.viewmodel.AppViewModelProvider.Factory)
    val uiState by actualViewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(documentUri, fileName, mimeType) {
        actualViewModel.initialize(documentUri, fileName, mimeType)
    }

    LaunchedEffect(uiState.message) {
        uiState.message?.let {
            snackbarHostState.showSnackbar(it)
            actualViewModel.clearMessages()
        }
    }
    LaunchedEffect(uiState.errorMessage) {
        uiState.errorMessage?.let {
            snackbarHostState.showSnackbar(it)
            actualViewModel.clearMessages()
        }
    }

    val rawDisplayFileName = uiState.currentFileName.ifEmpty { fileName }
    val displayUri = uiState.currentDocumentUri.ifEmpty { documentUri }
    val displayMimeType = uiState.currentMimeType.ifEmpty { mimeType }
    val displayFileName = remember(rawDisplayFileName, uiState.fileItem, displayMimeType) {
        FileNameUtils.displayFileName(
            storedName = rawDisplayFileName,
            originalName = uiState.fileItem?.originalName,
            mimeType = displayMimeType,
            extension = uiState.fileItem?.extension
        )
    }
    val readableType = remember(displayMimeType, displayFileName) {
        MimeTypeUtils.getReadableType(displayMimeType, FileNameUtils.extractExtension(displayFileName))
    }
    val retentionBadge = remember(uiState.fileItem) {
        uiState.fileItem?.let { formatRetentionBadge(it) }
    }

    val previewKind = remember(displayMimeType, displayFileName) {
        resolveFilePreviewKind(displayMimeType, displayFileName)
    }

    var showMenu by remember { mutableStateOf(false) }
    var showAboutSheet by remember { mutableStateOf(false) }
    var showTimerDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }

    fun shareFile() {
        try {
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = displayMimeType.ifEmpty { "*/*" }
                putExtra(Intent.EXTRA_STREAM, Uri.parse(displayUri))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(shareIntent, "Share Document"))
        } catch (e: Exception) {
            Log.e("FileViewer", "Share failed", e)
        }
    }

    fun printFile() {
        try {
            val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
            val jobName = "FileLens - $displayFileName"
            if (previewKind == FilePreviewKind.PDF) {
                printManager?.print(
                    jobName,
                    object : android.print.PrintDocumentAdapter() {
                        override fun onLayout(
                            oldAttributes: PrintAttributes?,
                            newAttributes: PrintAttributes?,
                            cancellationSignal: android.os.CancellationSignal?,
                            callback: LayoutResultCallback?,
                            extras: android.os.Bundle?
                        ) {
                            if (cancellationSignal?.isCanceled == true) {
                                callback?.onLayoutCancelled()
                                return
                            }
                            val pdi = android.print.PrintDocumentInfo.Builder(jobName)
                                .setContentType(android.print.PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                                .build()
                            callback?.onLayoutFinished(pdi, true)
                        }

                        override fun onWrite(
                            pages: Array<out android.print.PageRange>?,
                            destination: ParcelFileDescriptor?,
                            cancellationSignal: android.os.CancellationSignal?,
                            callback: WriteResultCallback?
                        ) {
                            try {
                                context.contentResolver.openInputStream(Uri.parse(displayUri))?.use { input ->
                                    java.io.FileOutputStream(destination?.fileDescriptor).use { output ->
                                        input.copyTo(output)
                                    }
                                }
                                callback?.onWriteFinished(arrayOf(android.print.PageRange.ALL_PAGES))
                            } catch (e: Exception) {
                                callback?.onWriteFailed(e.message)
                            }
                        }
                    },
                    PrintAttributes.Builder().build()
                )
            } else {
                shareFile()
            }
        } catch (e: Exception) {
            Log.e("FileViewer", "Print failed", e)
        }
    }

    Scaffold(
        topBar = {
            AppTopBar(
                title = displayFileName,
                subtitle = buildList {
                    add(readableType)
                    uiState.fileItem?.let {
                        if (it.sizeBytes > 0) add(FileNameUtils.formatFileSize(it.sizeBytes))
                    }
                    retentionBadge?.let { add(it.first) }
                }.joinToString(" · "),
                canNavigateBack = true,
                onNavigateBack = onNavigateBack,
                containerColor = MaterialTheme.colorScheme.surface,
                showBottomDivider = true,
                actions = {
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(
                                imageVector = Icons.Outlined.MoreVert,
                                contentDescription = "Document options"
                            )
                        }
                        DropdownMenu(
                            expanded = showMenu,
                            onDismissRequest = { showMenu = false },
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            DropdownMenuItem(
                                text = { Text("About") },
                                onClick = {
                                    showMenu = false
                                    showAboutSheet = true
                                },
                                leadingIcon = {
                                    Icon(Icons.Outlined.Info, contentDescription = null)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Set Timer") },
                                onClick = {
                                    showMenu = false
                                    showTimerDialog = true
                                },
                                leadingIcon = {
                                    Icon(Icons.Outlined.Schedule, contentDescription = null)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Rename") },
                                onClick = {
                                    showMenu = false
                                    showRenameDialog = true
                                },
                                leadingIcon = {
                                    Icon(Icons.Outlined.Edit, contentDescription = null)
                                }
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            ViewerBottomToolbar(
                previewKind = previewKind,
                onShare = { shareFile() },
                onPrint = { printFile() }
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
            when (previewKind) {
                FilePreviewKind.PDF -> PdfViewer(
                    documentUri = displayUri,
                    modifier = Modifier.fillMaxSize()
                )
                FilePreviewKind.IMAGE -> ImageViewer(
                    context = context,
                    documentUri = displayUri,
                    modifier = Modifier.fillMaxSize()
                )
                FilePreviewKind.TEXT -> TextViewer(
                    context = context,
                    documentUri = displayUri,
                    fileName = displayFileName,
                    modifier = Modifier.fillMaxSize()
                )
                FilePreviewKind.WORD,
                FilePreviewKind.PRESENTATION -> OfficePdfViewer(
                    context = context,
                    documentUri = displayUri,
                    fileName = displayFileName,
                    kind = previewKind,
                    modifier = Modifier.fillMaxSize()
                )
                FilePreviewKind.SPREADSHEET -> SpreadsheetViewer(
                    context = context,
                    documentUri = displayUri,
                    fileName = displayFileName,
                    modifier = Modifier.fillMaxSize()
                )
                FilePreviewKind.UNSUPPORTED -> UnsupportedPreview(
                    mimeType = displayMimeType,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }

    if (showAboutSheet) {
        AboutDocumentSheet(
            fileItem = uiState.fileItem,
            currentFileName = displayFileName,
            currentMimeType = displayMimeType,
            onDismiss = { showAboutSheet = false },
            onSetTimerClick = {
                showAboutSheet = false
                showTimerDialog = true
            }
        )
    }

    if (showTimerDialog) {
        SetTimerDialog(
            currentDurationLabel = uiState.fileItem?.retentionDuration,
            onDismiss = { showTimerDialog = false },
            onConfirm = { duration ->
                showTimerDialog = false
                actualViewModel.setRetentionTimer(duration)
            }
        )
    }

    if (showRenameDialog) {
        RenameFileDialog(
            currentName = rawDisplayFileName,
            onDismiss = { showRenameDialog = false },
            onConfirm = { newName ->
                showRenameDialog = false
                actualViewModel.renameFile(newName) {}
            }
        )
    }
}

@Composable
private fun ViewerBottomToolbar(
    previewKind: FilePreviewKind,
    onShare: () -> Unit,
    onPrint: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.lg, vertical = Spacing.xs),
                horizontalArrangement = Arrangement.spacedBy(Spacing.md, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onShare) {
                    Icon(
                        imageVector = Icons.Outlined.Share,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Share",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                if (previewKind != FilePreviewKind.UNSUPPORTED) {
                    TextButton(onClick = onPrint) {
                        Icon(
                            imageVector = Icons.Outlined.Print,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (previewKind == FilePreviewKind.PDF) "Print" else "Export",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutDocumentSheet(
    fileItem: FileItem?,
    currentFileName: String,
    currentMimeType: String,
    onDismiss: () -> Unit,
    onSetTimerClick: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val dateFormat = remember { SimpleDateFormat("dd MMM yyyy · HH:mm", Locale.getDefault()) }
    val displayName = FileNameUtils.displayFileName(
        storedName = currentFileName,
        originalName = fileItem?.originalName,
        mimeType = currentMimeType,
        extension = fileItem?.extension
    )
    val readableType = MimeTypeUtils.getReadableType(
        currentMimeType,
        fileItem?.extension ?: FileNameUtils.extractExtension(displayName)
    )

    val duration = fileItem?.retentionDuration
    val expiry = fileItem?.expiryTimestamp
    val now = System.currentTimeMillis()
    val retentionTone = when {
        fileItem?.isInRecycleBin == true -> StatusTone.WARNING
        duration.isNullOrBlank() -> StatusTone.NEUTRAL
        duration.equals(RetentionDuration.FOREVER.label, ignoreCase = true) -> StatusTone.READY
        expiry != null && now >= expiry -> StatusTone.WARNING
        expiry != null -> StatusTone.ACCENT
        else -> StatusTone.NEUTRAL
    }
    val retentionStatusLabel = when {
        fileItem?.isInRecycleBin == true -> "In Recycle Bin"
        duration.isNullOrBlank() -> "No timer"
        duration.equals(RetentionDuration.FOREVER.label, ignoreCase = true) -> "Kept permanently"
        expiry != null && now >= expiry -> "Review due"
        expiry != null -> "Active"
        else -> "Configured"
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.xl)
                .padding(bottom = Spacing.xxl)
                .verticalScroll(rememberScrollState())
        ) {
            // Document Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                FileTypeIconBadge(
                    mimeType = currentMimeType,
                    fileName = displayName,
                    size = 46.dp
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = readableType,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                StatusPill(
                    label = retentionStatusLabel,
                    tone = retentionTone,
                    showDot = true
                )
            }

            Spacer(Modifier.height(20.dp))

            Text(
                text = "Document Information",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(10.dp))

            EditorialCard(
                containerColor = MaterialTheme.colorScheme.background,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
            ) {
                AboutDetailItem(label = "Document name", value = displayName)
                AboutDetailItem(label = "File type", value = "$readableType (${currentMimeType.ifEmpty { "unknown" }})")
                AboutDetailItem(
                    label = "File size",
                    value = if (fileItem != null && fileItem.sizeBytes > 0) formatFileSize(fileItem.sizeBytes) else "Unknown"
                )
                AboutDetailItem(
                    label = "Saved date",
                    value = if (fileItem != null) dateFormat.format(Date(fileItem.importedAt)) else "Unknown"
                )
                AboutDetailItem(
                    label = "Current folder",
                    value = fileItem?.folderPath?.ifEmpty { "Root" } ?: "Managed storage"
                )
                if (!fileItem?.originalFolderPath.isNullOrBlank()) {
                    AboutDetailItem(
                        label = "Original folder",
                        value = fileItem?.originalFolderPath.orEmpty()
                    )
                }
                if (fileItem != null && fileItem.originalName.isNotBlank() && fileItem.originalName != displayName) {
                    AboutDetailItem(label = "Original filename", value = fileItem.originalName)
                }
                if (fileItem?.isInRecycleBin == true) {
                    AboutDetailItem(
                        label = "Recycled on",
                        value = fileItem.recycledAt?.let { dateFormat.format(Date(it)) } ?: "Unknown"
                    )
                }
            }

            Spacer(Modifier.height(20.dp))

            Text(
                text = "Retention Schedule",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(10.dp))

            EditorialCard(
                containerColor = MaterialTheme.colorScheme.background,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
            ) {
                if (duration.isNullOrBlank()) {
                    AboutDetailItem(label = "Retention duration", value = "Not set")
                    AboutDetailItem(label = "Retention status", value = "No expiry configured")
                } else if (duration.equals(RetentionDuration.FOREVER.label, ignoreCase = true)) {
                    AboutDetailItem(label = "Retention duration", value = "Forever")
                    AboutDetailItem(label = "Expiry timestamp", value = "No expiry")
                    AboutDetailItem(label = "Remaining time", value = "Indefinite")
                    AboutDetailItem(label = "Retention status", value = "Kept permanently")
                } else if (expiry != null && now >= expiry) {
                    AboutDetailItem(label = "Retention duration", value = duration)
                    AboutDetailItem(label = "Expiry timestamp", value = dateFormat.format(Date(expiry)))
                    AboutDetailItem(label = "Remaining time", value = "Expired")
                    AboutDetailItem(label = "Retention status", value = "Retention ended — awaiting decision")
                } else if (expiry != null) {
                    val remainingMs = (expiry - now).coerceAtLeast(0L)
                    val remainingDays = remainingMs / (1000L * 60L * 60L * 24L)
                    val remainingHours = (remainingMs / (1000L * 60L * 60L)) % 24L
                    val remainingStr = when {
                        remainingDays > 0 && remainingHours > 0 ->
                            "$remainingDays day${if (remainingDays == 1L) "" else "s"}, $remainingHours hr${if (remainingHours == 1L) "" else "s"}"
                        remainingDays > 0 ->
                            "$remainingDays day${if (remainingDays == 1L) "" else "s"}"
                        remainingHours > 0 ->
                            "$remainingHours hour${if (remainingHours == 1L) "" else "s"}"
                        else -> "Less than 1 hour"
                    }

                    AboutDetailItem(label = "Retention duration", value = duration)
                    AboutDetailItem(label = "Expiry timestamp", value = dateFormat.format(Date(expiry)))
                    AboutDetailItem(label = "Remaining time", value = remainingStr)
                    AboutDetailItem(label = "Retention status", value = "Active")
                }
            }

            Spacer(Modifier.height(16.dp))

            PrimaryActionButton(
                text = if (duration.isNullOrBlank()) "Set Retention Timer" else "Change Retention Timer",
                icon = Icons.Outlined.Schedule,
                onClick = onSetTimerClick,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun AboutDetailItem(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(16.dp))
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

@Composable
fun SetTimerDialog(
    currentDurationLabel: String?,
    onDismiss: () -> Unit,
    onConfirm: (RetentionDuration) -> Unit
) {
    val options = listOf(
        RetentionDuration.ONE_DAY,
        RetentionDuration.THREE_DAYS,
        RetentionDuration.ONE_WEEK,
        RetentionDuration.TWO_WEEKS,
        RetentionDuration.ONE_MONTH,
        RetentionDuration.TWO_MONTHS,
        RetentionDuration.FOREVER
    )

    var selected by remember {
        mutableStateOf(
            options.firstOrNull { it.label.equals(currentDurationLabel, ignoreCase = true) } ?: RetentionDuration.ONE_DAY
        )
    }

    val previewExpiry = remember(selected) {
        val now = System.currentTimeMillis()
        when {
            selected == RetentionDuration.FOREVER -> "No expiry"
            selected.days != null -> {
                val exp = now + java.util.concurrent.TimeUnit.DAYS.toMillis(selected.days!!.toLong())
                SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(Date(exp))
            }
            selected.months != null -> {
                val cal = java.util.Calendar.getInstance()
                cal.timeInMillis = now
                cal.add(java.util.Calendar.MONTH, selected.months!!)
                SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(cal.time)
            }
            else -> ""
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(18.dp),
        title = {
            Text(
                text = "Set Retention Timer",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Choose how long FileLens should keep this document before reminding you.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                options.forEach { option ->
                    val isSelected = selected == option
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (isSelected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surface
                            )
                            .clickable { selected = option }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = isSelected,
                            onClick = { selected = option },
                            colors = RadioButtonDefaults.colors(
                                selectedColor = MaterialTheme.colorScheme.primary
                            )
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = option.label,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Scheduled reminder: $previewExpiry",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(selected) },
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
}

@Composable
fun RenameFileDialog(
    currentName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val extension = FileNameUtils.extractExtension(currentName)
    val baseName = FileNameUtils.stripExtension(currentName)
    var nameInput by remember { mutableStateOf(baseName) }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(18.dp),
        title = {
            Text(
                text = "Rename Document",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = {
                        nameInput = it
                        errorText = null
                    },
                    label = { Text("Document name") },
                    suffix = {
                        if (extension.isNotEmpty()) {
                            Text(".$extension", color = MaterialTheme.colorScheme.primary)
                        }
                    },
                    singleLine = true,
                    isError = errorText != null,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorText != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = errorText!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = nameInput.trim()
                    if (trimmed.isEmpty()) {
                        errorText = "File name cannot be empty."
                    } else if (trimmed.contains(Regex("[/\\\\:*?\"<>|]"))) {
                        errorText = "Invalid character in file name."
                    } else {
                        val fullName = if (extension.isNotEmpty()) "$trimmed.$extension" else trimmed
                        onConfirm(fullName)
                    }
                },
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Text("Rename")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
}

private fun formatFileSize(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB")
    val digitGroups = (Math.log10(bytes.toDouble()) / Math.log10(1024.0)).toInt()
    return String.format(Locale.getDefault(), "%.1f %s", bytes / Math.pow(1024.0, digitGroups.toDouble()), units[digitGroups])
}

@Composable
private fun PdfViewer(documentUri: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var sessionState by remember(documentUri) {
        mutableStateOf<PdfSessionState>(PdfSessionState.Loading)
    }
    var retryKey by remember(documentUri) { mutableIntStateOf(0) }

    LaunchedEffect(documentUri, retryKey) {
        sessionState = PdfSessionState.Loading
        var session: PdfRendererSession? = null
        try {
            withContext(Dispatchers.IO) {
                PdfRendererSession.open(context, Uri.parse(documentUri))
                    .also { session = it }
            }
            sessionState = PdfSessionState.Ready(checkNotNull(session))
            awaitCancellation()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.e("FileViewer", "Failed to open PDF viewer session.", error)
            sessionState = PdfSessionState.Error(viewerErrorMessage(error, FilePreviewKind.PDF))
        } catch (error: OutOfMemoryError) {
            Log.e("FileViewer", "Insufficient memory to open PDF viewer session.", error)
            sessionState = PdfSessionState.Error(viewerErrorMessage(error, FilePreviewKind.PDF))
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                try {
                    session?.close()
                } catch (error: Exception) {
                    Log.w("FileViewer", "Failed to close PDF viewer resources.", error)
                }
            }
        }
    }

    when (val state = sessionState) {
        PdfSessionState.Loading -> ViewerLoading(modifier)
        is PdfSessionState.Error -> ViewerError(
            state.message,
            modifier,
            onRetry = { retryKey += 1 }
        )
        is PdfSessionState.Ready -> PdfDocumentView(state.session, modifier)
    }
}

@Composable
private fun OfficePdfViewer(
    context: Context,
    documentUri: String,
    fileName: String,
    kind: FilePreviewKind,
    modifier: Modifier = Modifier
) {
    var sessionState by remember(documentUri, kind) {
        mutableStateOf<OfficePdfSessionState>(OfficePdfSessionState.Loading)
    }
    var retryKey by remember(documentUri, kind) { mutableIntStateOf(0) }

    LaunchedEffect(documentUri, fileName, kind, retryKey) {
        sessionState = OfficePdfSessionState.Loading
        var session: PdfRendererSession? = null
        var convertedPdf: File? = null
        var licenseApplied = false
        try {
            withContext(Dispatchers.IO) {
                val converted = OfficeDocumentLoader.convertToPdf(
                    context = context,
                    uri = Uri.parse(documentUri),
                    fileName = fileName,
                    kind = kind
                )
                convertedPdf = converted.pdfFile
                licenseApplied = converted.licenseApplied
                session = PdfRendererSession.open(context, Uri.fromFile(converted.pdfFile))
            }
            sessionState = OfficePdfSessionState.Ready(
                session = checkNotNull(session),
                licenseApplied = licenseApplied
            )
            awaitCancellation()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Log.e("FileViewer", "Failed to render Office document $fileName.", error)
            sessionState = OfficePdfSessionState.Error(viewerErrorMessage(error, kind))
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                try {
                    session?.close()
                } catch (error: Exception) {
                    Log.w("FileViewer", "Failed to close Office PDF rendering resources.", error)
                }
                convertedPdf?.let { file ->
                    if (file.exists() && !file.delete()) {
                        Log.w("FileViewer", "Failed to remove a temporary Office PDF.")
                    }
                }
            }
        }
    }

    when (val state = sessionState) {
        OfficePdfSessionState.Loading -> ViewerLoading(modifier)
        is OfficePdfSessionState.Error -> ViewerError(
            state.message,
            modifier,
            onRetry = { retryKey += 1 }
        )
        is OfficePdfSessionState.Ready -> Column(modifier) {
            if (!state.licenseApplied) EvaluationModeNotice()
            PdfDocumentView(
                session = state.session,
                modifier = Modifier.weight(1f),
                itemLabel = if (kind == FilePreviewKind.PRESENTATION) "slide" else "page"
            )
        }
    }
}

@Composable
private fun PdfDocumentView(
    session: PdfRendererSession,
    modifier: Modifier = Modifier,
    itemLabel: String = "page"
) {
    if (session.pageCount <= 0) {
        ViewerError("This PDF does not contain any pages.", modifier)
        return
    }

    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    var currentPage by remember(session) { mutableIntStateOf(1) }
    var visiblePageIndices by remember(session) { mutableStateOf(setOf(0)) }
    var pageInput by remember(session) { mutableStateOf("1") }
    var zoom by remember(session) { mutableFloatStateOf(1f) }
    val interactionSource = remember { MutableInteractionSource() }
    val pageInputFocused by interactionSource.collectIsFocusedAsState()

    LaunchedEffect(listState, session.pageCount) {
        snapshotFlow {
            listState.layoutInfo.visibleItemsInfo
                .map { it.index }
                .toSet()
        }.distinctUntilChanged()
            .collect { visibleIndices ->
                if (visibleIndices.isNotEmpty()) {
                    visiblePageIndices = visibleIndices
                    currentPage = clampPdfPageNumber(
                        visibleIndices.minOrNull()?.plus(1) ?: currentPage,
                        session.pageCount
                    )
                }
            }
    }
    LaunchedEffect(currentPage, pageInputFocused) {
        if (!pageInputFocused) pageInput = currentPage.toString()
    }

    Column(modifier = modifier) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(12.dp)
        ) {
            items(session.pageCount, key = { it }) { index ->
                PdfPage(
                    session = session,
                    pageIndex = index,
                    isVisible = index in visiblePageIndices,
                    zoom = zoom,
                    onZoomChange = { zoom = it }
                )
            }
        }

        HorizontalDivider()
        PdfControls(
            currentPage = currentPage,
            pageCount = session.pageCount,
            pageInput = pageInput,
            onPageInputChanged = { pageInput = it.filter(Char::isDigit).take(6) },
            interactionSource = interactionSource,
            itemLabel = itemLabel,
            zoom = zoom,
            onZoomChange = { zoom = it },
            onNavigateToPage = { requestedPage ->
                val target = clampPdfPageNumber(requestedPage, session.pageCount)
                coroutineScope.launch {
                    listState.animateScrollToItem(target - 1)
                }
            }
        )
    }
}

@Composable
private fun PdfPage(
    session: PdfRendererSession,
    pageIndex: Int,
    isVisible: Boolean,
    zoom: Float,
    onZoomChange: (Float) -> Unit
) {
    val density = LocalDensity.current
    var pageState by remember(session, pageIndex) {
        mutableStateOf<PdfPageState>(PdfPageState.Loading)
    }
    var retryKey by remember(session, pageIndex) { mutableIntStateOf(0) }

    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth().clipToBounds()
    ) {
        val targetWidth = with(density) { maxWidth.roundToPx().coerceAtLeast(1) }
        LaunchedEffect(session, pageIndex, targetWidth, isVisible, zoom, retryKey) {
            pageState = PdfPageState.Loading
            if (!isVisible) return@LaunchedEffect
            try {
                pageState = PdfPageState.Ready(
                    session.renderPage(
                        pageIndex,
                        (targetWidth * zoom).roundToInt().coerceAtLeast(1)
                    )
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.e("FileViewer", "Failed to render PDF page ${pageIndex + 1}.", error)
                pageState = PdfPageState.Error(viewerErrorMessage(error, FilePreviewKind.PDF))
            } catch (error: OutOfMemoryError) {
                Log.e("FileViewer", "Insufficient memory to render PDF page ${pageIndex + 1}.", error)
                pageState = PdfPageState.Error(viewerErrorMessage(error, FilePreviewKind.PDF))
            }
        }

        // Keep bitmap alive for GC to handle cleanly; do not manually recycle in onDispose
        // while Compose drawing pass is still in flight on Android canvas

        when (val state = pageState) {
            PdfPageState.Loading -> Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(300.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
            is PdfPageState.Error -> ViewerError(
                state.message,
                Modifier.fillMaxWidth(),
                onRetry = { retryKey += 1 }
            )
            is PdfPageState.Ready -> {
                val page = state.page
                val imageWidth = maxWidth * zoom
                val imageHeight = imageWidth / page.aspectRatio
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(imageHeight)
                        .border(1.dp, MaterialTheme.colorScheme.outline)
                        .horizontalScroll(rememberScrollState())
                ) {
                    Image(
                        bitmap = page.bitmap.asImageBitmap(),
                        contentDescription = "PDF page ${pageIndex + 1}",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .width(imageWidth)
                            .height(imageHeight)
                    )
                }
            }
        }
    }
}

@Composable
private fun PdfControls(
    currentPage: Int,
    pageCount: Int,
    pageInput: String,
    onPageInputChanged: (String) -> Unit,
    interactionSource: MutableInteractionSource,
    itemLabel: String,
    zoom: Float,
    onZoomChange: (Float) -> Unit,
    onNavigateToPage: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            IconButton(
                enabled = currentPage > 1,
                onClick = { onNavigateToPage(currentPage - 1) }
            ) {
                Icon(
                    Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                    contentDescription = "Previous $itemLabel"
                )
            }
            OutlinedTextField(
                value = pageInput,
                onValueChange = onPageInputChanged,
                modifier = Modifier.width(68.dp),
                interactionSource = interactionSource,
                singleLine = true,
                shape = RoundedCornerShape(8.dp),
                textStyle = MaterialTheme.typography.bodyMedium.copy(textAlign = TextAlign.Center),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Go
                ),
                keyboardActions = KeyboardActions(
                    onGo = { onNavigateToPage(pageInput.toIntOrNull() ?: currentPage) }
                )
            )
            Text(
                text = "of $pageCount $itemLabel${if (pageCount == 1) "" else "s"}",
                modifier = Modifier.padding(horizontal = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            IconButton(
                enabled = currentPage < pageCount,
                onClick = { onNavigateToPage(currentPage + 1) }
            ) {
                Icon(
                    Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                    contentDescription = "Next $itemLabel"
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                enabled = zoom > MIN_VIEWER_ZOOM,
                onClick = { onZoomChange((zoom - ZOOM_BUTTON_STEP).coerceAtLeast(MIN_VIEWER_ZOOM)) }
            ) {
                Icon(Icons.Outlined.ZoomOut, contentDescription = "Zoom out")
            }
            Text(
                text = "${(zoom * 100).roundToInt()}%",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            IconButton(
                enabled = zoom < MAX_VIEWER_ZOOM,
                onClick = { onZoomChange((zoom + ZOOM_BUTTON_STEP).coerceAtMost(MAX_VIEWER_ZOOM)) }
            ) {
                Icon(Icons.Outlined.ZoomIn, contentDescription = "Zoom in")
            }
            TextButton(onClick = { onZoomChange(MIN_VIEWER_ZOOM) }) {
                Icon(Icons.Outlined.FitScreen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Fit", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun ImageViewer(
    context: Context,
    documentUri: String,
    modifier: Modifier = Modifier
) {
    var loadState by remember(documentUri) { mutableStateOf<ImageLoadState>(ImageLoadState.Loading) }
    var retryKey by remember(documentUri) { mutableIntStateOf(0) }
    var zoom by remember(documentUri) { mutableFloatStateOf(1f) }
    var rotation by remember(documentUri) { mutableFloatStateOf(0f) }
    var pan by remember(documentUri) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(documentUri, retryKey) {
        loadState = ImageLoadState.Loading
        try {
            loadState = ImageLoadState.Ready(
                ViewerContentLoader(context.contentResolver).loadImage(Uri.parse(documentUri))
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: OutOfMemoryError) {
            Log.e("FileViewer", "Insufficient memory to decode image.", error)
            loadState = ImageLoadState.Error(viewerErrorMessage(error, FilePreviewKind.IMAGE))
        } catch (error: Exception) {
            Log.e("FileViewer", "Failed to decode image.", error)
            loadState = ImageLoadState.Error(viewerErrorMessage(error, FilePreviewKind.IMAGE))
        }
    }

        // Keep bitmap alive for GC to handle cleanly; do not manually recycle in onDispose
        // while Compose drawing pass is still in flight on Android canvas

    when (val state = loadState) {
        ImageLoadState.Loading -> ViewerLoading(modifier)
        is ImageLoadState.Error -> ViewerError(
            message = state.message,
            modifier = modifier,
            onRetry = { retryKey += 1 }
        )
        is ImageLoadState.Ready -> Column(modifier) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clipToBounds(),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    bitmap = state.bitmap.asImageBitmap(),
                    contentDescription = "Image preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(documentUri) {
                            detectTransformGestures { _, panChange, zoomChange, _ ->
                                zoom = (zoom * zoomChange).coerceIn(MIN_VIEWER_ZOOM, MAX_VIEWER_ZOOM)
                                pan += panChange
                            }
                        }
                        .graphicsLayer {
                            scaleX = zoom
                            scaleY = zoom
                            rotationZ = rotation
                            translationX = pan.x
                            translationY = pan.y
                        }
                )
            }
            ImageControls(
                zoom = zoom,
                onZoomChange = { zoom = it },
                onRotate = { rotation = (rotation + 90f) % 360f },
                onFit = {
                    zoom = MIN_VIEWER_ZOOM
                    rotation = 0f
                    pan = Offset.Zero
                }
            )
        }
    }
}

@Composable
private fun ImageControls(
    zoom: Float,
    onZoomChange: (Float) -> Unit,
    onRotate: () -> Unit,
    onFit: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                enabled = zoom > MIN_VIEWER_ZOOM,
                onClick = { onZoomChange((zoom - ZOOM_BUTTON_STEP).coerceAtLeast(MIN_VIEWER_ZOOM)) }
            ) {
                Icon(Icons.Outlined.ZoomOut, contentDescription = "Zoom out")
            }
            Text(
                text = "${(zoom * 100).roundToInt()}%",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            IconButton(
                enabled = zoom < MAX_VIEWER_ZOOM,
                onClick = { onZoomChange((zoom + ZOOM_BUTTON_STEP).coerceAtMost(MAX_VIEWER_ZOOM)) }
            ) {
                Icon(Icons.Outlined.ZoomIn, contentDescription = "Zoom in")
            }
            IconButton(onClick = onRotate) {
                Icon(Icons.AutoMirrored.Outlined.RotateRight, contentDescription = "Rotate image")
            }
            TextButton(onClick = onFit) {
                Icon(Icons.Outlined.FitScreen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Fit", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun TextViewer(
    context: Context,
    documentUri: String,
    fileName: String,
    modifier: Modifier = Modifier
) {
    var loadState by remember(documentUri) { mutableStateOf<TextLoadState>(TextLoadState.Loading) }
    var retryKey by remember(documentUri) { mutableIntStateOf(0) }

    LaunchedEffect(documentUri, retryKey) {
        loadState = TextLoadState.Loading
        try {
            loadState = TextLoadState.Ready(
                ViewerContentLoader(context.contentResolver).loadText(Uri.parse(documentUri))
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            loadState = TextLoadState.Error(error.localizedMessage ?: "The text file could not be loaded.")
        }
    }

    when (val state = loadState) {
        TextLoadState.Loading -> ViewerLoading(modifier)
        is TextLoadState.Error -> ViewerError(
            state.message,
            modifier,
            onRetry = { retryKey += 1 }
        )
        is TextLoadState.Ready -> Column(modifier.padding(Spacing.lg)) {
            if (state.preview.truncated) {
                Text(
                    "Preview limited to the first ${state.preview.text.length} characters.",
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(8.dp))
            }
            Text(
                text = state.preview.text.ifEmpty { "This file is empty." },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(12.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                    .padding(Spacing.lg),
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = if (fileName.substringAfterLast('.', "").lowercase() in setOf("csv", "log")) {
                        FontFamily.Monospace
                    } else {
                        MaterialTheme.typography.bodyMedium.fontFamily
                    }
                )
            )
        }
    }
}

@Composable
private fun SpreadsheetViewer(
    context: Context,
    documentUri: String,
    fileName: String,
    modifier: Modifier = Modifier
) {
    var sessionState by remember(documentUri) {
        mutableStateOf<SpreadsheetSessionState>(SpreadsheetSessionState.Loading)
    }
    var retryKey by remember(documentUri) { mutableIntStateOf(0) }

    LaunchedEffect(documentUri, fileName, retryKey) {
        sessionState = SpreadsheetSessionState.Loading
        var session: SpreadsheetViewerSession? = null
        try {
            withContext(Dispatchers.IO) {
                session = OfficeDocumentLoader.openSpreadsheet(
                    context = context,
                    uri = Uri.parse(documentUri),
                    fileName = fileName
                )
            }
            sessionState = SpreadsheetSessionState.Ready(checkNotNull(session))
            awaitCancellation()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.e("FileViewer", "Failed to open spreadsheet $fileName.", error)
            sessionState = SpreadsheetSessionState.Error(
                viewerErrorMessage(error, FilePreviewKind.SPREADSHEET)
            )
        } catch (error: OutOfMemoryError) {
            Log.e("FileViewer", "Insufficient memory to open spreadsheet $fileName.", error)
            sessionState = SpreadsheetSessionState.Error(
                viewerErrorMessage(error, FilePreviewKind.SPREADSHEET)
            )
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                try {
                    session?.close()
                } catch (error: Exception) {
                    Log.w("FileViewer", "Failed to close spreadsheet resources.", error)
                }
            }
        }
    }

    when (val state = sessionState) {
        SpreadsheetSessionState.Loading -> ViewerLoading(modifier)
        is SpreadsheetSessionState.Error -> ViewerError(
            state.message,
            modifier,
            onRetry = { retryKey += 1 }
        )
        is SpreadsheetSessionState.Ready -> SpreadsheetDocumentView(state.session, modifier)
    }
}

@Composable
private fun SpreadsheetDocumentView(
    session: SpreadsheetViewerSession,
    modifier: Modifier = Modifier
) {
    var selectedSheet by remember(session) { mutableIntStateOf(0) }
    var sheetState by remember(session) {
        mutableStateOf<SpreadsheetSheetState>(SpreadsheetSheetState.Loading)
    }

    LaunchedEffect(session, selectedSheet) {
        sheetState = SpreadsheetSheetState.Loading
        try {
            val preview = withContext(Dispatchers.IO) {
                session.readSheetPreview(selectedSheet)
            }
            sheetState = SpreadsheetSheetState.Ready(preview)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.e("FileViewer", "Failed to read spreadsheet sheet ${selectedSheet + 1}.", error)
            sheetState = SpreadsheetSheetState.Error(
                viewerErrorMessage(error, FilePreviewKind.SPREADSHEET)
            )
        } catch (error: OutOfMemoryError) {
            Log.e("FileViewer", "Insufficient memory to read spreadsheet sheet ${selectedSheet + 1}.", error)
            sheetState = SpreadsheetSheetState.Error(
                viewerErrorMessage(error, FilePreviewKind.SPREADSHEET)
            )
        }
    }

    Column(modifier.padding(12.dp)) {
        if (!session.licenseApplied) EvaluationModeNotice()
        if (session.sheetNames.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically
            ) {
                session.sheetNames.forEachIndexed { index, name ->
                    Surface(
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .clickable { selectedSheet = index },
                        shape = RoundedCornerShape(8.dp),
                        color = if (index == selectedSheet) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surface
                        }
                    ) {
                        Text(
                            text = name,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            color = if (index == selectedSheet) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        when (val state = sheetState) {
            SpreadsheetSheetState.Loading -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
            is SpreadsheetSheetState.Error -> ViewerError(
                state.message,
                Modifier.fillMaxSize()
            )
            is SpreadsheetSheetState.Ready -> SpreadsheetTable(
                preview = state.preview,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun SpreadsheetTable(
    preview: SpreadsheetSheetPreview,
    modifier: Modifier = Modifier
) {
    Column(modifier.fillMaxWidth()) {
        if (preview.truncated) {
            Text(
                "Previewing the first ${preview.rows.size} of ${preview.totalRows} rows and up to " +
                    "$MAX_SPREADSHEET_PREVIEW_COLUMNS columns.",
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.tertiaryContainer, RoundedCornerShape(8.dp))
                    .padding(10.dp),
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(8.dp))
        }

        if (preview.totalRows == 0 || preview.totalColumns == 0) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("This worksheet is empty.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Column
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            item {
                Row(
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .background(MaterialTheme.colorScheme.secondaryContainer),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SpreadsheetCellText("#", true, Modifier.width(48.dp))
                    repeat(minOf(preview.totalColumns, MAX_SPREADSHEET_PREVIEW_COLUMNS)) { column ->
                        SpreadsheetCellText(
                            excelColumnName(column),
                            true,
                            Modifier.width(SPREADSHEET_CELL_WIDTH)
                        )
                    }
                }
                HorizontalDivider()
            }
            items(preview.rows.size) { rowIndex ->
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SpreadsheetCellText(
                        (rowIndex + 1).toString(),
                        true,
                        Modifier.width(48.dp)
                    )
                    preview.rows[rowIndex].forEach { cell ->
                        SpreadsheetCellText(
                            cell.value,
                            cell.isBold,
                            Modifier.width(SPREADSHEET_CELL_WIDTH)
                        )
                    }
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun SpreadsheetCellText(
    value: String,
    isBold: Boolean,
    modifier: Modifier = Modifier
) {
    Text(
        text = value.ifEmpty { " " },
        modifier = modifier.padding(horizontal = 8.dp, vertical = 6.dp),
        style = MaterialTheme.typography.bodySmall,
        fontWeight = if (isBold) FontWeight.Bold else FontWeight.Normal,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun EvaluationModeNotice() {
    Text(
        "Aspose license not installed. This preview may have evaluation restrictions.",
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.tertiaryContainer, RoundedCornerShape(8.dp))
            .padding(10.dp),
        color = MaterialTheme.colorScheme.onTertiaryContainer,
        style = MaterialTheme.typography.bodySmall
    )
}

private fun excelColumnName(columnIndex: Int): String {
    var value = columnIndex + 1
    val result = StringBuilder()
    while (value > 0) {
        val remainder = (value - 1) % 26
        result.append(('A'.code + remainder).toChar())
        value = (value - 1) / 26
    }
    return result.reverse().toString()
}

@Composable
private fun UnsupportedPreview(
    mimeType: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(Spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.Description,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(28.dp)
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = "Preview unavailable",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "FileLens cannot render this file format (${mimeType.ifBlank { "unknown type" }}) directly.",
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ViewerLoading(modifier: Modifier = Modifier) {
    LoadingIndicator(
        message = "Opening document…",
        modifier = modifier
    )
}

@Composable
private fun ViewerError(
    message: String,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null
) {
    Column(
        modifier = modifier.padding(Spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = message,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error
        )
        if (onRetry != null) {
            Spacer(Modifier.height(14.dp))
            SecondaryActionButton(
                text = "Retry",
                icon = Icons.Outlined.Refresh,
                onClick = onRetry
            )
        }
    }
}

private sealed interface PdfSessionState {
    data object Loading : PdfSessionState
    data class Ready(val session: PdfRendererSession) : PdfSessionState
    data class Error(val message: String) : PdfSessionState
}

private sealed interface OfficePdfSessionState {
    data object Loading : OfficePdfSessionState
    data class Ready(val session: PdfRendererSession, val licenseApplied: Boolean) :
        OfficePdfSessionState
    data class Error(val message: String) : OfficePdfSessionState
}

private sealed interface SpreadsheetSessionState {
    data object Loading : SpreadsheetSessionState
    data class Ready(val session: SpreadsheetViewerSession) : SpreadsheetSessionState
    data class Error(val message: String) : SpreadsheetSessionState
}

private sealed interface SpreadsheetSheetState {
    data object Loading : SpreadsheetSheetState
    data class Ready(val preview: SpreadsheetSheetPreview) : SpreadsheetSheetState
    data class Error(val message: String) : SpreadsheetSheetState
}

private sealed interface PdfPageState {
    data object Loading : PdfPageState
    data class Ready(val page: RenderedPdfPage) : PdfPageState
    data class Error(val message: String) : PdfPageState
}

private sealed interface ImageLoadState {
    data object Loading : ImageLoadState
    data class Ready(val bitmap: Bitmap) : ImageLoadState
    data class Error(val message: String) : ImageLoadState
}

private sealed interface TextLoadState {
    data object Loading : TextLoadState
    data class Ready(val preview: BoundedTextPreview) : TextLoadState
    data class Error(val message: String) : TextLoadState
}

private data class RenderedPdfPage(
    val bitmap: Bitmap,
    val aspectRatio: Float
)

private class PdfRendererSession private constructor(
    private val descriptor: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
    private val cachedFile: File?
) {
    private val mutex = Mutex()
    val pageCount: Int = renderer.pageCount

    suspend fun renderPage(pageIndex: Int, availableWidth: Int): RenderedPdfPage =
        mutex.withLock {
            val renderedPage = withContext(NonCancellable + Dispatchers.IO) {
                require(pageIndex in 0 until pageCount)
                val page = renderer.openPage(pageIndex)
                var bitmap: Bitmap? = null
                try {
                    val dimensions = calculatePdfRenderDimensions(
                        page.width,
                        page.height,
                        availableWidth
                    )
                    bitmap = Bitmap.createBitmap(
                        dimensions.first,
                        dimensions.second,
                        Bitmap.Config.ARGB_8888
                    )
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    RenderedPdfPage(
                        bitmap = checkNotNull(bitmap),
                        aspectRatio = dimensions.first.toFloat() / dimensions.second
                    )
                } catch (error: Throwable) {
                    bitmap?.recycle()
                    throw error
                } finally {
                    page.close()
                }
            }
            try {
                currentCoroutineContext().ensureActive()
                renderedPage
            } catch (cancelled: CancellationException) {
                renderedPage.bitmap.recycle()
                throw cancelled
            }
        }

    suspend fun close() = mutex.withLock {
        var closeFailure: Exception? = null
        try {
            renderer.close()
        } catch (error: Exception) {
            closeFailure = error
        } finally {
            try {
                descriptor.close()
            } catch (error: Exception) {
                if (closeFailure == null) closeFailure = error
            }
            cachedFile?.let { file ->
                if (file.exists() && !file.delete() && closeFailure == null) {
                    closeFailure = IOException("Temporary PDF data could not be removed.")
                }
            }
        }
        closeFailure?.let { throw it }
    }

    companion object {
        fun open(context: Context, uri: Uri): PdfRendererSession {
            var directDescriptor: ParcelFileDescriptor? = null
            return try {
                directDescriptor = context.contentResolver.openFileDescriptor(uri, "r")
                    ?: throw FileNotFoundException("The PDF URI did not provide a readable file.")
                createSession(directDescriptor, cachedFile = null)
            } catch (error: SecurityException) {
                directDescriptor?.close()
                throw error
            } catch (error: OutOfMemoryError) {
                directDescriptor?.close()
                throw error
            } catch (directFailure: Exception) {
                directDescriptor?.close()
                openFromCache(context, uri, directFailure)
            }
        }

        private fun openFromCache(
            context: Context,
            uri: Uri,
            directFailure: Exception
        ): PdfRendererSession {
            val cachedFile = copyViewerUriToCache(
                context.contentResolver,
                uri,
                context.cacheDir,
                "filelens-viewer-",
                ".pdf"
            )
            try {
                val descriptor = ParcelFileDescriptor.open(
                    cachedFile,
                    ParcelFileDescriptor.MODE_READ_ONLY
                )
                return try {
                    createSession(descriptor, cachedFile)
                } catch (error: Throwable) {
                    try {
                        descriptor.close()
                    } catch (closeError: Exception) {
                        error.addSuppressed(closeError)
                    }
                    throw error
                }
            } catch (error: Throwable) {
                cachedFile.delete()
                if (error !== directFailure) error.addSuppressed(directFailure)
                throw error
            }
        }

        private fun createSession(
            descriptor: ParcelFileDescriptor,
            cachedFile: File?
        ): PdfRendererSession {
            val renderer = PdfRenderer(descriptor)
            return try {
                PdfRendererSession(descriptor, renderer, cachedFile)
            } catch (error: Throwable) {
                try {
                    renderer.close()
                } catch (closeError: Exception) {
                    error.addSuppressed(closeError)
                }
                throw error
            }
        }
    }
}

internal fun calculatePdfRenderDimensions(
    pageWidth: Int,
    pageHeight: Int,
    availableWidth: Int,
    maxLongEdge: Int = MAX_PDF_RENDER_LONG_EDGE,
    maxPixels: Long = MAX_PDF_RENDER_PIXELS
): Pair<Int, Int> {
    require(pageWidth > 0 && pageHeight > 0 && availableWidth > 0)
    val scale = min(
        min(availableWidth.toDouble() / pageWidth, maxLongEdge.toDouble() / max(pageWidth, pageHeight)),
        sqrt(maxPixels.toDouble() / (pageWidth.toDouble() * pageHeight))
    )
    return max(1, (pageWidth * scale).toInt()) to
        max(1, (pageHeight * scale).toInt())
}

internal fun clampPdfPageNumber(requestedPage: Int, pageCount: Int): Int {
    require(pageCount > 0)
    return requestedPage.coerceIn(1, pageCount)
}

private const val MIN_VIEWER_ZOOM = 1f
private const val MAX_VIEWER_ZOOM = 4f
private const val ZOOM_BUTTON_STEP = 0.25f
private const val MAX_PDF_RENDER_LONG_EDGE = 2000
private const val MAX_PDF_RENDER_PIXELS = 2_000_000L
private const val MAX_SPREADSHEET_PREVIEW_COLUMNS = 32
private val SPREADSHEET_CELL_WIDTH = 136.dp
