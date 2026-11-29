package com.example.intelligentfileorganizer.storage

import android.content.Context
import android.net.Uri
import android.util.Log
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream

data class ConvertedOfficeDocument(
    val pdfFile: File,
    val licenseApplied: Boolean
)

data class SpreadsheetCellPreview(
    val value: String,
    val isBold: Boolean
)

data class SpreadsheetSheetPreview(
    val name: String,
    val rows: List<List<SpreadsheetCellPreview>>,
    val totalRows: Int,
    val totalColumns: Int,
    val truncated: Boolean
)

class SpreadsheetViewerSession internal constructor(
    private val sourceFile: File,
    private val workbook: com.aspose.cells.Workbook,
    val sheetNames: List<String>,
    val licenseApplied: Boolean
) {
    fun readSheetPreview(sheetIndex: Int): SpreadsheetSheetPreview {
        require(sheetIndex in sheetNames.indices)
        val worksheet = workbook.worksheets.get(sheetIndex)
        val cells = worksheet.cells
        val totalRows = (cells.maxDataRow + 1).coerceAtLeast(0)
        val totalColumns = (cells.maxDataColumn + 1).coerceAtLeast(0)
        val visibleRows = minOf(totalRows, MAX_PREVIEW_ROWS)
        val visibleColumns = minOf(totalColumns, MAX_PREVIEW_COLUMNS)
        val rows = (0 until visibleRows).map { rowIndex ->
            (0 until visibleColumns).map { columnIndex ->
                val cell = cells.get(rowIndex, columnIndex)
                SpreadsheetCellPreview(
                    value = cell.stringValue.orEmpty().take(MAX_CELL_CHARACTERS),
                    isBold = cell.style.font.isBold
                )
            }
        }
        return SpreadsheetSheetPreview(
            name = worksheet.name,
            rows = rows,
            totalRows = totalRows,
            totalColumns = totalColumns,
            truncated = totalRows > visibleRows || totalColumns > visibleColumns
        )
    }

    fun close() {
        try {
            workbook.dispose()
        } finally {
            sourceFile.delete()
        }
    }
}

object OfficeDocumentLoader {

    fun convertToPdf(
        context: Context,
        uri: Uri,
        fileName: String,
        kind: FilePreviewKind
    ): ConvertedOfficeDocument {
        require(kind == FilePreviewKind.WORD || kind == FilePreviewKind.PRESENTATION)
        val sourceFile = cacheSource(context, uri, fileName, kind)
        var outputFile: File? = null
        try {
            val convertedFile = File.createTempFile("filelens-office-", ".pdf", context.cacheDir)
            outputFile = convertedFile
            convertedFile.delete()
            val licensed = when (kind) {
                FilePreviewKind.WORD -> {
                    try {
                        WordDocumentPdfConverter.convertToPdf(sourceFile, convertedFile, fileName)
                        true
                    } catch (nativeError: Throwable) {
                        Log.w("OfficeDocumentLoader", "Native Word conversion encountered an issue, trying Aspose: ${nativeError.message}")
                        try {
                            val applied = AsposeOfficeLicenseManager.applyWords(context)
                            val document = com.aspose.words.Document(sourceFile.absolutePath)
                            document.save(convertedFile.absolutePath, com.aspose.words.SaveFormat.PDF)
                            applied
                        } catch (asposeError: Throwable) {
                            Log.e("OfficeDocumentLoader", "Both native and Aspose Word conversion failed.", asposeError)
                            throw nativeError
                        }
                    }
                }
                FilePreviewKind.PRESENTATION -> {
                    val applied = AsposeOfficeLicenseManager.applySlides(context)
                    val presentation = com.aspose.slides.Presentation(sourceFile.absolutePath)
                    try {
                        presentation.save(
                            convertedFile.absolutePath,
                            com.aspose.slides.SaveFormat.Pdf
                        )
                    } finally {
                        presentation.dispose()
                    }
                    applied
                }
                else -> error("Unsupported Office-to-PDF conversion kind: $kind")
            }
            if (!convertedFile.isFile || convertedFile.length() == 0L) {
                throw IOException("The Office converter did not produce a readable PDF.")
            }
            if (convertedFile.length() > MAX_CONVERTED_PDF_BYTES) {
                throw IOException("The converted PDF exceeds the viewer's size limit.")
            }
            return ConvertedOfficeDocument(convertedFile, licensed)
        } catch (error: Throwable) {
            outputFile?.delete()
            throw error
        } finally {
            sourceFile.delete()
        }
    }

    fun openSpreadsheet(
        context: Context,
        uri: Uri,
        fileName: String
    ): SpreadsheetViewerSession {
        val sourceFile = cacheSource(context, uri, fileName, FilePreviewKind.SPREADSHEET)
        var workbook: com.aspose.cells.Workbook? = null
        try {
            val licensed = AsposeOfficeLicenseManager.applyCells(context)
            val loadedWorkbook = com.aspose.cells.Workbook(sourceFile.absolutePath)
            workbook = loadedWorkbook
            val sheetNames = (0 until loadedWorkbook.worksheets.count)
                .map { index -> loadedWorkbook.worksheets.get(index).name }
            if (sheetNames.isEmpty()) {
                throw IOException("This spreadsheet does not contain any worksheets.")
            }
            workbook = null
            return SpreadsheetViewerSession(sourceFile, loadedWorkbook, sheetNames, licensed)
        } catch (error: Throwable) {
            try {
                workbook?.dispose()
            } catch (closeError: Exception) {
                error.addSuppressed(closeError)
            }
            sourceFile.delete()
            throw error
        }
    }

    private fun cacheSource(
        context: Context,
        uri: Uri,
        fileName: String,
        kind: FilePreviewKind
    ): File {
        val extension = fileName.substringAfterLast('.', "").lowercase()
        val normalizedExtension = extension.ifEmpty {
            when (kind) {
                FilePreviewKind.WORD -> "docx"
                FilePreviewKind.SPREADSHEET -> "xlsx"
                FilePreviewKind.PRESENTATION -> "pptx"
                else -> ""
            }
        }
        if (normalizedExtension !in OFFICE_EXTENSIONS) {
            throw IOException("This Office file extension is not supported.")
        }
        return copyViewerUriToCache(
            contentResolver = context.contentResolver,
            uri = uri,
            cacheDirectory = context.cacheDir,
            prefix = "filelens-office-source-",
            suffix = ".$normalizedExtension",
            maxBytes = MAX_OFFICE_SOURCE_BYTES
        )
    }
}

private object AsposeOfficeLicenseManager {
    private val lock = Any()
    private val appliedProducts = mutableSetOf<String>()

    fun applyWords(context: Context): Boolean =
        apply(context, "Aspose.Words.Android.via.Java.lic", "Words") {
            com.aspose.words.License().setLicense(it)
        }

    fun applyCells(context: Context): Boolean =
        apply(context, "Aspose.Cells.Android.via.Java.lic", "Cells") {
            com.aspose.cells.License().setLicense(it)
        }

    fun applySlides(context: Context): Boolean =
        apply(context, "Aspose.Slides.Android.via.Java.lic", "Slides") {
            com.aspose.slides.License().setLicense(it)
        }

    private fun apply(
        context: Context,
        licenseName: String,
        product: String,
        setLicense: (InputStream) -> Unit
    ): Boolean = synchronized(lock) {
        if (product in appliedProducts) return@synchronized true
        val stream = try {
            context.assets.open("aspose/$licenseName")
        } catch (missing: FileNotFoundException) {
            Log.w(TAG, "$product license is not installed; preview will use evaluation mode.")
            return@synchronized false
        }
        stream.use(setLicense)
        appliedProducts += product
        true
    }

    private const val TAG = "AsposeOfficeLicense"
}

private const val MAX_OFFICE_SOURCE_BYTES = 100L * 1024 * 1024
private const val MAX_CONVERTED_PDF_BYTES = 250L * 1024 * 1024
private const val MAX_PREVIEW_ROWS = 1_000
private const val MAX_PREVIEW_COLUMNS = 32
private const val MAX_CELL_CHARACTERS = 512
private val OFFICE_EXTENSIONS = setOf("doc", "docx", "xls", "xlsx", "ppt", "pptx")
