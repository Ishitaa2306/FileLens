package com.example.intelligentfileorganizer.domain.analyzer

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper

internal data class PdfPageTextSelection(
    val text: BoundedTextResult?,
    val source: DocumentPageExtractionSource
)

internal fun extractPdfPageText(
    document: PDDocument,
    pageIndex: Int,
    maxCharacters: Int,
    cancellationCheck: (() -> Unit)? = null
): BoundedTextResult {
    require(pageIndex >= 0)
    val stripper = PDFTextStripper().apply {
        startPage = pageIndex + 1
        endPage = pageIndex + 1
        sortByPosition = true
        lineSeparator = "\n"
        paragraphStart = "\n"
        paragraphEnd = ""
        pageStart = ""
        pageEnd = ""
    }

    return runBoundedPdfTextExtraction(
        maxCharacters = maxCharacters,
        cancellationCheck = cancellationCheck
    ) { writer ->
        stripper.writeText(document, writer)
    }
}

internal fun selectPdfPageText(
    embeddedText: BoundedTextResult,
    ocrText: BoundedTextResult?,
    pageIsVisuallyBlank: Boolean,
    minEmbeddedTextCharacters: Int
): PdfPageTextSelection {
    require(minEmbeddedTextCharacters > 0)

    if (embeddedText.truncated ||
        embeddedText.meaningfulCharacterCount >= minEmbeddedTextCharacters
    ) {
        return PdfPageTextSelection(embeddedText, DocumentPageExtractionSource.PDF_TEXT_LAYER)
    }

    if (pageIsVisuallyBlank) {
        return if (embeddedText.text.isNotBlank()) {
            PdfPageTextSelection(embeddedText, DocumentPageExtractionSource.PDF_TEXT_LAYER)
        } else {
            PdfPageTextSelection(null, DocumentPageExtractionSource.BLANK)
        }
    }

    val hasEmbeddedText = embeddedText.text.isNotBlank()
    val hasOcrText = ocrText?.text?.isNotBlank() == true
    return when {
        !hasOcrText && hasEmbeddedText ->
            PdfPageTextSelection(embeddedText, DocumentPageExtractionSource.PDF_TEXT_LAYER)
        hasOcrText && (!hasEmbeddedText ||
            ocrText.meaningfulCharacterCount > embeddedText.meaningfulCharacterCount
        ) -> PdfPageTextSelection(ocrText, DocumentPageExtractionSource.PDF_OCR)
        hasEmbeddedText ->
            PdfPageTextSelection(embeddedText, DocumentPageExtractionSource.PDF_TEXT_LAYER)
        ocrText != null ->
            PdfPageTextSelection(ocrText, DocumentPageExtractionSource.PDF_OCR)
        else ->
            PdfPageTextSelection(null, DocumentPageExtractionSource.PDF_OCR)
    }
}
