package com.example.intelligentfileorganizer.domain.analyzer

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PdfTextExtractionTest {

    @Before
    fun initializePdfBox() {
        PDFBoxResourceLoader.init(ApplicationProvider.getApplicationContext<Context>())
    }

    @Test
    fun extractionSortsTextByVisualPositionAndKeepsPagesInDocumentOrder() {
        PDDocument().use { document ->
            val firstPage = PDPage()
            val secondPage = PDPage()
            document.addPage(firstPage)
            document.addPage(secondPage)
            PDPageContentStream(document, firstPage).use { stream ->
                writeText(stream, "Bottom line", 40f, 60f)
                writeText(stream, "Top line", 40f, 700f)
            }
            PDPageContentStream(document, secondPage).use { stream ->
                writeText(stream, "Second page", 40f, 700f)
            }

            val firstPageText = extractPdfPageText(document, 0, maxCharacters = 1000)
            val secondPageText = extractPdfPageText(document, 1, maxCharacters = 1000)
            val accumulator = BoundedPdfTextAccumulator(maxCharacters = 1000)
            accumulator.appendPage(firstPageText.text)
            accumulator.appendPage(secondPageText.text)

            assertTrue(firstPageText.text.indexOf("Top line") < firstPageText.text.indexOf("Bottom line"))
            assertTrue(accumulator.toString().indexOf("Top line") < accumulator.toString().indexOf("Second page"))
            assertTrue(accumulator.toString().contains("Bottom line"))
        }
    }

    private fun writeText(stream: PDPageContentStream, text: String, x: Float, y: Float) {
        stream.beginText()
        stream.setFont(PDType1Font.HELVETICA, 12f)
        stream.newLineAtOffset(x, y)
        stream.showText(text)
        stream.endText()
    }
}
