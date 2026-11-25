package com.example.intelligentfileorganizer.storage

import androidx.exifinterface.media.ExifInterface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringReader

class ViewerContentLoaderTest {

    @Test
    fun previewKindRecognizesSupportedFormatsAndRejectsUnsupportedTypes() {
        assertEquals(FilePreviewKind.PDF, resolveFilePreviewKind("application/pdf", "file.pdf"))
        assertEquals(FilePreviewKind.IMAGE, resolveFilePreviewKind("image/webp", "image.webp"))
        assertEquals(FilePreviewKind.IMAGE, resolveFilePreviewKind("image/heic", "image.heic"))
        assertEquals(FilePreviewKind.IMAGE, resolveFilePreviewKind("application/octet-stream", "animation.gif"))
        assertEquals(FilePreviewKind.IMAGE, resolveFilePreviewKind("application/octet-stream", "photo.jpeg"))
        assertEquals(FilePreviewKind.TEXT, resolveFilePreviewKind("text/plain", "notes.log"))
        assertEquals(FilePreviewKind.TEXT, resolveFilePreviewKind("", "table.csv"))
        assertEquals(FilePreviewKind.TEXT, resolveFilePreviewKind("", "readme.md"))
        assertEquals(FilePreviewKind.WORD, resolveFilePreviewKind("application/msword", "report.doc"))
        assertEquals(
            FilePreviewKind.WORD,
            resolveFilePreviewKind("", "report.docx")
        )
        assertEquals(
            FilePreviewKind.SPREADSHEET,
            resolveFilePreviewKind("application/vnd.ms-excel", "sheet.xls")
        )
        assertEquals(
            FilePreviewKind.SPREADSHEET,
            resolveFilePreviewKind("", "sheet.xlsx")
        )
        assertEquals(
            FilePreviewKind.PRESENTATION,
            resolveFilePreviewKind("application/vnd.ms-powerpoint", "slides.ppt")
        )
        assertEquals(
            FilePreviewKind.PRESENTATION,
            resolveFilePreviewKind("", "slides.pptx")
        )
        assertEquals(FilePreviewKind.UNSUPPORTED, resolveFilePreviewKind("application/zip", "archive.zip"))
    }

    @Test
    fun boundedTextPreviewDistinguishesExactAndOverLimitContent() {
        val exact = readBoundedText(StringReader("line one\nline two"), maxCharacters = 17)
        val over = readBoundedText(StringReader("123456789"), maxCharacters = 8)

        assertEquals("line one\nline two", exact.text)
        assertFalse(exact.truncated)
        assertEquals("12345678", over.text)
        assertTrue(over.truncated)
    }

    @Test
    fun imageSampleSizeRespectsDimensionAndPixelLimitsWithoutUnnecessaryReduction() {
        assertEquals(1, calculateViewerImageSampleSize(2200, 1100, 4096, 8_000_000))
        assertEquals(2, calculateViewerImageSampleSize(4401, 2200, 4096, 8_000_000))
        assertEquals(4, calculateViewerImageSampleSize(9000, 6000, 4096, 8_000_000))
    }

    @Test
    fun finalImageDimensionsStayInsideBothLimitsAndPreserveAspectRatio() {
        val dimensions = calculateViewerImageDimensions(4401, 2200, 4096, 8_000_000)

        assertTrue(maxOf(dimensions.first, dimensions.second) <= 4096)
        assertTrue(dimensions.first.toLong() * dimensions.second <= 8_000_000)
        assertTrue(kotlin.math.abs(dimensions.first.toFloat() / dimensions.second - 2f) < 0.002f)
    }

    @Test
    fun imageOrientationCoversRotationsAndMirroring() {
        assertEquals(ViewerImageOrientation(90, true), viewerImageOrientation(ExifInterface.ORIENTATION_TRANSPOSE))
        assertEquals(ViewerImageOrientation(270, true), viewerImageOrientation(ExifInterface.ORIENTATION_TRANSVERSE))
        assertEquals(ViewerImageOrientation(0, false), viewerImageOrientation(ExifInterface.ORIENTATION_UNDEFINED))
    }
}
