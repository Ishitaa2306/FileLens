package com.example.intelligentfileorganizer.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfViewerSizingTest {

    @Test
    fun pageRenderDimensionsPreserveAspectRatioWithinMemoryBounds() {
        val dimensions = calculatePdfRenderDimensions(
            pageWidth = 20_000,
            pageHeight = 30_000,
            availableWidth = 1_200
        )

        assertTrue(maxOf(dimensions.first, dimensions.second) <= 2_000)
        assertTrue(dimensions.first.toLong() * dimensions.second <= 2_000_000L)
        assertTrue(kotlin.math.abs(dimensions.first.toFloat() / dimensions.second - 2f / 3f) < 0.002f)
    }

    @Test
    fun pageNavigationClampsRequestsToDocumentBounds() {
        assertEquals(1, clampPdfPageNumber(-1, 25))
        assertEquals(7, clampPdfPageNumber(7, 25))
        assertEquals(25, clampPdfPageNumber(99, 25))
    }

    @Test(expected = IllegalArgumentException::class)
    fun pageNavigationRejectsDocumentsWithoutPages() {
        clampPdfPageNumber(1, 0)
    }
}
