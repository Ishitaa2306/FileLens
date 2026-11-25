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
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material.icons.automirrored.filled.RotateRight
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

@Composable
fun FileViewerScreen(
    documentUri: String,
    fileName: String,
    mimeType: String,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val previewKind = remember(mimeType, fileName) {
        resolveFilePreviewKind(mimeType, fileName)
    }

    Scaffold(
        topBar = {
            AppTopBar(
                title = fileName,
                canNavigateBack = true,
                onNavigateBack = onNavigateBack
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        when (previewKind) {
            FilePreviewKind.PDF -> PdfViewer(
                documentUri = documentUri,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
            )
            FilePreviewKind.IMAGE -> ImageViewer(
                context = context,
                documentUri = documentUri,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
            )
            FilePreviewKind.TEXT -> TextViewer(
                context = context,
                documentUri = documentUri,
                fileName = fileName,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
            )
            FilePreviewKind.WORD,
            FilePreviewKind.PRESENTATION -> OfficePdfViewer(
                context = context,
                documentUri = documentUri,
                fileName = fileName,
                kind = previewKind,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
            )
            FilePreviewKind.SPREADSHEET -> SpreadsheetViewer(
                context = context,
                documentUri = documentUri,
                fileName = fileName,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
            )
            FilePreviewKind.UNSUPPORTED -> UnsupportedPreview(
                mimeType = mimeType,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
            )
        }
    }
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
        } catch (error: Exception) {
            Log.e("FileViewer", "Failed to render Office document $fileName.", error)
            sessionState = OfficePdfSessionState.Error(viewerErrorMessage(error, kind))
        } catch (error: OutOfMemoryError) {
            Log.e("FileViewer", "Insufficient memory to render Office document $fileName.", error)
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

        DisposableEffect(pageState) {
            onDispose {
                (pageState as? PdfPageState.Ready)?.page?.bitmap?.let { bitmap ->
                    if (!bitmap.isRecycled) bitmap.recycle()
                }
            }
        }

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
                    Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = "Previous $itemLabel"
                )
            }
            OutlinedTextField(
                value = pageInput,
                onValueChange = onPageInputChanged,
                modifier = Modifier
                    .width(78.dp),
                interactionSource = interactionSource,
                singleLine = true,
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
                style = MaterialTheme.typography.bodyMedium
            )
            IconButton(
                enabled = currentPage < pageCount,
                onClick = { onNavigateToPage(currentPage + 1) }
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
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
                Icon(Icons.Default.ZoomOut, contentDescription = "Zoom out")
            }
            Text("${(zoom * 100).roundToInt()}%", style = MaterialTheme.typography.labelMedium)
            IconButton(
                enabled = zoom < MAX_VIEWER_ZOOM,
                onClick = { onZoomChange((zoom + ZOOM_BUTTON_STEP).coerceAtMost(MAX_VIEWER_ZOOM)) }
            ) {
                Icon(Icons.Default.ZoomIn, contentDescription = "Zoom in")
            }
            TextButton(onClick = { onZoomChange(MIN_VIEWER_ZOOM) }) {
                Icon(Icons.Default.FitScreen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Fit")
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

    DisposableEffect(loadState) {
        onDispose {
            (loadState as? ImageLoadState.Ready)?.bitmap?.let { bitmap ->
                if (!bitmap.isRecycled) bitmap.recycle()
            }
        }
    }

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
            Icon(Icons.Default.ZoomOut, contentDescription = "Zoom out")
        }
        Text("${(zoom * 100).roundToInt()}%", style = MaterialTheme.typography.labelMedium)
        IconButton(
            enabled = zoom < MAX_VIEWER_ZOOM,
            onClick = { onZoomChange((zoom + ZOOM_BUTTON_STEP).coerceAtMost(MAX_VIEWER_ZOOM)) }
        ) {
            Icon(Icons.Default.ZoomIn, contentDescription = "Zoom in")
        }
        IconButton(onClick = onRotate) {
            Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = "Rotate image")
        }
        TextButton(onClick = onFit) {
            Icon(Icons.Default.FitScreen, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("Fit")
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
        is TextLoadState.Ready -> Column(modifier.padding(12.dp)) {
            if (state.preview.truncated) {
                Text(
                    "Preview limited to the first ${state.preview.text.length} characters.",
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.tertiaryContainer, RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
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
                    .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(10.dp))
                    .padding(14.dp),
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
        modifier = modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            "Preview unavailable",
            style = MaterialTheme.typography.titleLarge
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "FileLens cannot preview this file type (${mimeType.ifBlank { "unknown type" }}).",
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ViewerLoading(modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

@Composable
private fun ViewerError(
    message: String,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null
) {
    Column(
        modifier = modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(message, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.error)
        if (onRetry != null) {
            Spacer(Modifier.height(12.dp))
            TextButton(onClick = onRetry) {
                Icon(Icons.Default.Refresh, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Retry")
            }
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
