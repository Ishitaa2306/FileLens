package com.example.intelligentfileorganizer.storage

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import android.util.Log
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

/**
 * Robust, offline, native Word-to-PDF converter for Android.
 * Converts both DOCX (Office Open XML) and DOC (binary Word 97-2004) documents
 * into high-fidelity multi-page PDF documents.
 */
object WordDocumentPdfConverter {

    private const val TAG = "WordPdfConverter"
    private const val PAGE_WIDTH = 595 // A4 standard width (points)
    private const val PAGE_HEIGHT = 842 // A4 standard height (points)
    private const val MARGIN_LEFT = 48f
    private const val MARGIN_RIGHT = 48f
    private const val MARGIN_TOP = 54f
    private const val MARGIN_BOTTOM = 54f
    private const val PRINTABLE_WIDTH = (PAGE_WIDTH - MARGIN_LEFT - MARGIN_RIGHT).toInt()

    data class ParagraphBlock(
        val content: CharSequence,
        val alignment: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL,
        val spacingBefore: Float = 4f,
        val spacingAfter: Float = 6f,
        val isPageBreakBefore: Boolean = false,
        val isHeading: Boolean = false
    )

    fun convertToPdf(sourceFile: File, outputFile: File, displayName: String = sourceFile.name): File {
        val extension = sourceFile.extension.lowercase()
        val blocks = when (extension) {
            "docx" -> parseDocx(sourceFile)
            "doc" -> parseDoc(sourceFile)
            else -> parseDocx(sourceFile).ifEmpty { parseDoc(sourceFile) }
        }

        try {
            renderBlocksWithAndroidPdfDocument(blocks, outputFile, displayName)
        } catch (t: Throwable) {
            Log.w(TAG, "Android native PdfDocument failed (${t.message}), using standard PDF generator fallback.")
            renderBlocksToRawPdf(blocks, outputFile, displayName)
        }
        return outputFile
    }

    // ==========================================
    // DOCX Parsing
    // ==========================================

    private fun parseDocx(file: File): List<ParagraphBlock> {
        return try {
            FileInputStream(file).use { fis ->
                ZipInputStream(fis).use { zip ->
                    var entry: ZipEntry? = zip.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory && entry.name == "word/document.xml") {
                            return parseDocumentXml(zip)
                        }
                        entry = zip.nextEntry
                    }
                    emptyList()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "DOCX zip parsing failed, falling back to raw stream text: ${e.message}")
            parseDoc(file)
        }
    }

    private fun parseDocumentXml(input: InputStream): List<ParagraphBlock> {
        val blocks = mutableListOf<ParagraphBlock>()
        val parser = Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
            setInput(input, "UTF-8")
        }

        var inParagraph = false
        var inRun = false
        var inText = false
        var currentParagraphText = SpannableStringBuilder()
        var currentRunText = StringBuilder()
        var isBold = false
        var isItalic = false
        var isUnderline = false
        var runColor: Int? = null
        var runFontSizePt: Float = 12f
        var paragraphAlignment = Layout.Alignment.ALIGN_NORMAL
        var isPageBreak = false
        var isHeading = false
        var headingLevel = 0

        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            val name = parser.name ?: ""
            when (parser.eventType) {
                XmlPullParser.START_TAG -> {
                    when (name) {
                        "p" -> {
                            inParagraph = true
                            currentParagraphText = SpannableStringBuilder()
                            paragraphAlignment = Layout.Alignment.ALIGN_NORMAL
                            isPageBreak = false
                            isHeading = false
                            headingLevel = 0
                        }
                        "pStyle" -> {
                            val styleVal = parser.getAttributeValue(null, "val") ?: ""
                            if (styleVal.startsWith("Heading", ignoreCase = true) ||
                                styleVal.startsWith("Title", ignoreCase = true)
                            ) {
                                isHeading = true
                                headingLevel = styleVal.filter { it.isDigit() }.toIntOrNull() ?: 1
                            }
                        }
                        "jc" -> {
                            val jcVal = parser.getAttributeValue(null, "val") ?: ""
                            paragraphAlignment = when (jcVal.lowercase()) {
                                "center" -> Layout.Alignment.ALIGN_CENTER
                                "right" -> Layout.Alignment.ALIGN_OPPOSITE
                                else -> Layout.Alignment.ALIGN_NORMAL
                            }
                        }
                        "br" -> {
                            val type = parser.getAttributeValue(null, "type")
                            if (type == "page") {
                                isPageBreak = true
                            } else {
                                currentParagraphText.append("\n")
                            }
                        }
                        "tab" -> {
                            currentParagraphText.append("    ")
                        }
                        "r" -> {
                            inRun = true
                            currentRunText = StringBuilder()
                            isBold = false
                            isItalic = false
                            isUnderline = false
                            runColor = null
                            runFontSizePt = if (isHeading) {
                                when (headingLevel) {
                                    1 -> 18f
                                    2 -> 15f
                                    3 -> 13f
                                    else -> 14f
                                }
                            } else 12f
                        }
                        "b" -> isBold = true
                        "i" -> isItalic = true
                        "u" -> isUnderline = true
                        "color" -> {
                            val hex = parser.getAttributeValue(null, "val")
                            if (!hex.isNullOrBlank() && hex.length == 6) {
                                try {
                                    runColor = Color.parseColor("#$hex")
                                } catch (_: Exception) {}
                            }
                        }
                        "sz" -> {
                            val halfPoints = parser.getAttributeValue(null, "val")?.toIntOrNull()
                            if (halfPoints != null && halfPoints > 0) {
                                runFontSizePt = (halfPoints / 2f).coerceIn(8f, 36f)
                            }
                        }
                        "t" -> {
                            inText = true
                        }
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inText && parser.text != null) {
                        currentRunText.append(parser.text)
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (name) {
                        "t" -> inText = false
                        "r" -> {
                            inRun = false
                            if (currentRunText.isNotEmpty()) {
                                val start = currentParagraphText.length
                                currentParagraphText.append(currentRunText)
                                val end = currentParagraphText.length

                                val fontStyle = when {
                                    isBold && isItalic -> Typeface.BOLD_ITALIC
                                    isBold -> Typeface.BOLD
                                    isItalic -> Typeface.ITALIC
                                    isHeading -> Typeface.BOLD
                                    else -> Typeface.NORMAL
                                }
                                if (fontStyle != Typeface.NORMAL) {
                                    currentParagraphText.setSpan(StyleSpan(fontStyle), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                                }
                                if (isUnderline) {
                                    currentParagraphText.setSpan(UnderlineSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                                }
                                if (runColor != null) {
                                    currentParagraphText.setSpan(ForegroundColorSpan(runColor!!), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                                }
                                currentParagraphText.setSpan(
                                    AbsoluteSizeSpan(runFontSizePt.toInt(), true),
                                    start,
                                    end,
                                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                                )
                            }
                        }
                        "p" -> {
                            inParagraph = false
                            if (currentParagraphText.isNotBlank() || isPageBreak) {
                                blocks.add(
                                    ParagraphBlock(
                                        content = currentParagraphText,
                                        alignment = paragraphAlignment,
                                        spacingBefore = if (isHeading) 12f else 3f,
                                        spacingAfter = if (isHeading) 6f else 4f,
                                        isPageBreakBefore = isPageBreak,
                                        isHeading = isHeading
                                    )
                                )
                            }
                        }
                    }
                }
            }
            parser.next()
        }
        return blocks
    }

    // ==========================================
    // DOC (Binary) Parsing
    // ==========================================

    private fun parseDoc(file: File): List<ParagraphBlock> {
        val blocks = mutableListOf<ParagraphBlock>()
        try {
            FileInputStream(file).use { input ->
                val bytes = input.readBytes()
                val text = extractReadableTextFromBinary(bytes)
                val lines = text.split("\n")
                for (line in lines) {
                    val trimmed = line.trim()
                    if (trimmed.isNotEmpty()) {
                        val isHeadingCandidate = trimmed.length < 60 && !trimmed.endsWith(".")
                        val spannable = SpannableStringBuilder(trimmed)
                        if (isHeadingCandidate) {
                            spannable.setSpan(StyleSpan(Typeface.BOLD), 0, spannable.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                            spannable.setSpan(AbsoluteSizeSpan(14, true), 0, spannable.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        } else {
                            spannable.setSpan(AbsoluteSizeSpan(12, true), 0, spannable.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        }
                        blocks.add(
                            ParagraphBlock(
                                content = spannable,
                                spacingBefore = if (isHeadingCandidate) 8f else 2f,
                                spacingAfter = if (isHeadingCandidate) 4f else 3f,
                                isHeading = isHeadingCandidate
                            )
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse binary DOC: ${e.message}", e)
        }
        return blocks
    }

    private fun extractReadableTextFromBinary(bytes: ByteArray): String {
        val sb = StringBuilder()
        var i = 0
        val len = bytes.size
        while (i < len) {
            val b = bytes[i].toInt() and 0xFF
            if (b in 0x20..0x7E || b == 0x0A || b == 0x0D || b == 0x09) {
                if (b == 0x0D || b == 0x0A) {
                    if (sb.isNotEmpty() && sb.last() != '\n') {
                        sb.append('\n')
                    }
                } else if (b == 0x09) {
                    sb.append("    ")
                } else {
                    sb.append(b.toChar())
                }
                i++
            } else if (i + 1 < len && bytes[i + 1].toInt() == 0 && b in 0x20..0x7E) {
                sb.append(b.toChar())
                i += 2
            } else {
                i++
            }
        }

        return sb.split('\n')
            .map { it.trim() }
            .filter { line ->
                val letterOrDigitCount = line.count { it.isLetterOrDigit() }
                letterOrDigitCount >= 3 || (letterOrDigitCount > 0 && line.length < 15)
            }
            .joinToString("\n")
    }

    // ==========================================
    // Android Framework PdfDocument Renderer
    // ==========================================

    private fun renderBlocksWithAndroidPdfDocument(
        blocks: List<ParagraphBlock>,
        outputFile: File,
        displayName: String
    ) {
        val pdfDocument = PdfDocument()
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 12f
        }
        val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.DKGRAY
            textSize = 9f
            textAlign = Paint.Align.CENTER
        }
        val headerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.GRAY
            textSize = 9f
            textAlign = Paint.Align.LEFT
        }
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.LTGRAY
            strokeWidth = 0.5f
        }

        var pageNumber = 1
        var currentPage: PdfDocument.Page? = null
        var currentCanvas: Canvas? = null
        var currentY = MARGIN_TOP

        fun startNewPage(): Canvas {
            currentPage?.let { page ->
                currentCanvas?.drawText(
                    "— Page $pageNumber —",
                    PAGE_WIDTH / 2f,
                    PAGE_HEIGHT - MARGIN_BOTTOM + 24f,
                    footerPaint
                )
                pdfDocument.finishPage(page)
                pageNumber++
            }

            val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
            val newPage = pdfDocument.startPage(pageInfo)
            currentPage = newPage
            val canvas = newPage.canvas

            canvas.drawColor(Color.WHITE)

            if (pageNumber > 1) {
                canvas.drawText(
                    displayName.take(50),
                    MARGIN_LEFT,
                    MARGIN_TOP - 20f,
                    headerPaint
                )
                canvas.drawLine(
                    MARGIN_LEFT,
                    MARGIN_TOP - 12f,
                    PAGE_WIDTH - MARGIN_RIGHT,
                    MARGIN_TOP - 12f,
                    dividerPaint
                )
            }

            currentCanvas = canvas
            currentY = MARGIN_TOP
            return canvas
        }

        var canvas = startNewPage()

        if (blocks.isEmpty()) {
            val emptySpannable = SpannableStringBuilder("Document: $displayName\n\n(No readable text found in document)")
            emptySpannable.setSpan(StyleSpan(Typeface.BOLD), 0, displayName.length + 10, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            val layout = StaticLayout.Builder.obtain(emptySpannable, 0, emptySpannable.length, textPaint, PRINTABLE_WIDTH)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(2f, 1.15f)
                .setIncludePad(false)
                .build()
            canvas.save()
            canvas.translate(MARGIN_LEFT, currentY)
            layout.draw(canvas)
            canvas.restore()
        } else {
            for (block in blocks) {
                if (block.isPageBreakBefore && currentY > MARGIN_TOP) {
                    canvas = startNewPage()
                }

                currentY += block.spacingBefore

                val text = if (block.content.isBlank()) " " else block.content
                val layout = StaticLayout.Builder.obtain(text, 0, text.length, textPaint, PRINTABLE_WIDTH)
                    .setAlignment(block.alignment)
                    .setLineSpacing(2f, 1.15f)
                    .setIncludePad(false)
                    .build()

                val maxY = PAGE_HEIGHT - MARGIN_BOTTOM

                if (currentY + layout.height <= maxY) {
                    canvas.save()
                    canvas.translate(MARGIN_LEFT, currentY)
                    layout.draw(canvas)
                    canvas.restore()
                    currentY += layout.height + block.spacingAfter
                } else if (currentY > MARGIN_TOP && layout.height <= (maxY - MARGIN_TOP)) {
                    canvas = startNewPage()
                    canvas.save()
                    canvas.translate(MARGIN_LEFT, currentY)
                    layout.draw(canvas)
                    canvas.restore()
                    currentY += layout.height + block.spacingAfter
                } else {
                    val lineCount = layout.lineCount
                    var lineStart = 0
                    while (lineStart < lineCount) {
                        val availableHeight = maxY - currentY
                        var linesToDraw = 0
                        var chunkHeight = 0f

                        while (lineStart + linesToDraw < lineCount) {
                            val nextLine = lineStart + linesToDraw
                            val lineH = (layout.getLineBottom(nextLine) - layout.getLineTop(nextLine)).toFloat()
                            if (chunkHeight + lineH > availableHeight && linesToDraw > 0) {
                                break
                            }
                            chunkHeight += lineH
                            linesToDraw++
                        }

                        if (linesToDraw == 0) {
                            canvas = startNewPage()
                            continue
                        }

                        val startChar = layout.getLineStart(lineStart)
                        val endChar = layout.getLineEnd(lineStart + linesToDraw - 1)
                        val subText = text.subSequence(startChar, endChar)

                        val subLayout = StaticLayout.Builder.obtain(subText, 0, subText.length, textPaint, PRINTABLE_WIDTH)
                            .setAlignment(block.alignment)
                            .setLineSpacing(2f, 1.15f)
                            .setIncludePad(false)
                            .build()

                        canvas.save()
                        canvas.translate(MARGIN_LEFT, currentY)
                        subLayout.draw(canvas)
                        canvas.restore()

                        currentY += subLayout.height
                        lineStart += linesToDraw

                        if (lineStart < lineCount) {
                            canvas = startNewPage()
                        }
                    }
                    currentY += block.spacingAfter
                }
            }
        }

        currentPage?.let { page ->
            currentCanvas?.drawText(
                "— Page $pageNumber —",
                PAGE_WIDTH / 2f,
                PAGE_HEIGHT - MARGIN_BOTTOM + 24f,
                footerPaint
            )
            pdfDocument.finishPage(page)
        }

        FileOutputStream(outputFile).use { fos ->
            pdfDocument.writeTo(fos)
        }
        pdfDocument.close()
    }

    // ==========================================
    // Standard Cross-Platform Raw PDF Renderer
    // ==========================================

    /**
     * Fallback standard PDF-1.4 writer using Helvetica.
     * Runs purely on any JVM/Android environment without native graphics dependencies.
     */
    fun renderBlocksToRawPdf(
        blocks: List<ParagraphBlock>,
        outputFile: File,
        displayName: String
    ) {
        val linesPerPage = 48
        val charWidthEstimate = 75

        val wrappedLines = mutableListOf<String>()
        if (blocks.isEmpty()) {
            wrappedLines.add("Document: $displayName")
            wrappedLines.add("")
            wrappedLines.add("(No readable text found in document)")
        } else {
            for (block in blocks) {
                val rawText = block.content.toString()
                for (paragraph in rawText.split('\n')) {
                    if (paragraph.isBlank()) {
                        wrappedLines.add("")
                    } else {
                        var remaining = paragraph
                        while (remaining.isNotEmpty()) {
                            if (remaining.length <= charWidthEstimate) {
                                wrappedLines.add(remaining)
                                break
                            }
                            var splitIdx = remaining.lastIndexOf(' ', charWidthEstimate)
                            if (splitIdx < 15) splitIdx = charWidthEstimate
                            wrappedLines.add(remaining.substring(0, splitIdx).trimEnd())
                            remaining = remaining.substring(splitIdx).trimStart()
                        }
                    }
                }
            }
        }

        val pageChunks = wrappedLines.chunked(linesPerPage).ifEmpty { listOf(listOf("Document: $displayName")) }
        val pageCount = pageChunks.size

        val out = ByteArrayOutputStream()
        val offsets = mutableListOf<Long>()

        fun write(str: String) {
            out.write(str.toByteArray(Charsets.ISO_8859_1))
        }

        fun writeObject(content: String): Int {
            offsets.add(out.size().toLong())
            val objIndex = offsets.size
            write("$objIndex 0 obj\n$content\nendobj\n")
            return objIndex
        }

        write("%PDF-1.4\n")

        val pageObjIndices = mutableListOf<Int>()
        val contentObjIndices = mutableListOf<Int>()

        val basePageObjIndex = 4
        val baseContentObjIndex = 4 + pageCount

        for (i in 0 until pageCount) {
            pageObjIndices.add(basePageObjIndex + i)
            contentObjIndices.add(baseContentObjIndex + i)
        }

        // Obj 1: Catalog
        writeObject("<< /Type /Catalog /Pages 2 0 R >>")

        // Obj 2: Pages
        val kids = pageObjIndices.joinToString(" ") { "$it 0 R" }
        writeObject("<< /Type /Pages /Kids [$kids] /Count $pageCount >>")

        // Obj 3: Font Helvetica
        writeObject("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>")

        // Page objects
        for (i in 0 until pageCount) {
            val contentIdx = contentObjIndices[i]
            writeObject(
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 3 0 R >> >> /Contents $contentIdx 0 R >>"
            )
        }

        // Content stream objects
        for (i in 0 until pageCount) {
            val chunk = pageChunks[i]
            val streamBuilder = StringBuilder()
            streamBuilder.append("BT\n/F1 11 Tf\n54 788 Td\n15 TL\n")

            for (line in chunk) {
                if (line.isEmpty()) {
                    streamBuilder.append("T*\n")
                } else {
                    val escaped = line
                        .replace("\\", "\\\\")
                        .replace("(", "\\(")
                        .replace(")", "\\)")
                    streamBuilder.append("($escaped)'\n")
                }
            }

            streamBuilder.append("ET\n")
            streamBuilder.append("BT\n/F1 9 Tf\n270 36 Td\n(Page ${i + 1} of $pageCount) Tj\nET\n")

            val streamBytes = streamBuilder.toString().toByteArray(Charsets.ISO_8859_1)
            val streamLength = streamBytes.size

            offsets.add(out.size().toLong())
            val streamObjIndex = offsets.size
            write("$streamObjIndex 0 obj\n<< /Length $streamLength >>\nstream\n")
            out.write(streamBytes)
            write("\nendstream\nendobj\n")
        }

        // Cross-reference table
        val startXref = out.size().toLong()
        write("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n")
        for (offset in offsets) {
            write(String.format("%010d 00000 n \n", offset))
        }

        write("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R >>\n")
        write("startxref\n$startXref\n%%EOF\n")

        FileOutputStream(outputFile).use { fos ->
            fos.write(out.toByteArray())
        }
    }
}
