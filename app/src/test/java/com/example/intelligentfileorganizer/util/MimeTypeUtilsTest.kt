package com.example.intelligentfileorganizer.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MimeTypeUtilsTest {

    @Test
    fun testIsSupported_byMimeType() {
        assertTrue(MimeTypeUtils.isSupported("application/pdf"))
        assertTrue(MimeTypeUtils.isSupported("application/msword"))
        assertTrue(MimeTypeUtils.isSupported("application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
        assertTrue(MimeTypeUtils.isSupported("image/jpeg"))
        assertTrue(MimeTypeUtils.isSupported("image/png"))
        assertTrue(MimeTypeUtils.isSupported("image/webp"))
        assertTrue(MimeTypeUtils.isSupported("text/plain"))
        assertTrue(MimeTypeUtils.isSupported("text/csv"))
        assertTrue(MimeTypeUtils.isSupported("text/markdown"))

        assertFalse(MimeTypeUtils.isSupported("video/mp4"))
        assertFalse(MimeTypeUtils.isSupported("audio/mpeg"))
        assertFalse(MimeTypeUtils.isSupported("application/zip"))
    }

    @Test
    fun testIsSupported_byFilenameExtensionFallback() {
        assertTrue(MimeTypeUtils.isSupported(null, "lecture_notes.pdf"))
        assertTrue(MimeTypeUtils.isSupported("application/octet-stream", "document.docx"))
        assertTrue(MimeTypeUtils.isSupported(null, "photo.JPG"))
        assertTrue(MimeTypeUtils.isSupported(null, "journal.log"))
        assertTrue(MimeTypeUtils.isSupported(null, "readme.md"))
        assertFalse(MimeTypeUtils.isSupported(null, "archive.rar"))
    }

    @Test
    fun testResolveMimeType() {
        assertEquals("application/pdf", MimeTypeUtils.resolveMimeType(null, "document.pdf"))
        assertEquals("application/msword", MimeTypeUtils.resolveMimeType("application/octet-stream", "letter.doc"))
        assertEquals(MimeTypeUtils.MIME_XLSX, MimeTypeUtils.resolveMimeType(null, "sheet.xlsx"))
        assertEquals(MimeTypeUtils.MIME_PPT, MimeTypeUtils.resolveMimeType(null, "deck.ppt"))
        assertEquals("image/png", MimeTypeUtils.resolveMimeType("image/png", "unnamed"))
        assertEquals("text/csv", MimeTypeUtils.resolveMimeType("application/octet-stream", "table.csv"))
    }

    @Test
    fun officeFormatsAreImportableWithoutExpandingAutomaticDownloadsSupport() {
        listOf("report.doc", "report.docx").forEach { fileName ->
            assertTrue(MimeTypeUtils.isSupported(null, fileName))
            assertTrue(MimeTypeUtils.isSupportedForImport(null, fileName))
        }

        listOf(
            "budget.xls",
            "budget.xlsx",
            "presentation.ppt",
            "presentation.pptx"
        ).forEach { fileName ->
            val mimeType = MimeTypeUtils.resolveMimeType(null, fileName)
            assertTrue(MimeTypeUtils.isSupportedForImport(mimeType, fileName))
            assertFalse(MimeTypeUtils.isSupported(mimeType, fileName))
        }
    }

    @Test
    fun testGetReadableType() {
        assertEquals("PDF Document", MimeTypeUtils.getReadableType("application/pdf", "pdf"))
        assertEquals("Word Document (DOC)", MimeTypeUtils.getReadableType("application/msword", "doc"))
        assertEquals("Word Document (DOCX)", MimeTypeUtils.getReadableType("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "docx"))
        assertEquals("Excel Workbook (XLS)", MimeTypeUtils.getReadableType(MimeTypeUtils.MIME_XLS, "xls"))
        assertEquals("Excel Workbook (XLSX)", MimeTypeUtils.getReadableType(MimeTypeUtils.MIME_XLSX, "xlsx"))
        assertEquals("PowerPoint Presentation (PPT)", MimeTypeUtils.getReadableType(MimeTypeUtils.MIME_PPT, "ppt"))
        assertEquals("PowerPoint Presentation (PPTX)", MimeTypeUtils.getReadableType(MimeTypeUtils.MIME_PPTX, "pptx"))
        assertEquals("JPEG Image", MimeTypeUtils.getReadableType("image/jpeg", "jpg"))
        assertEquals("PNG Image", MimeTypeUtils.getReadableType("image/png", "png"))
        assertEquals("WebP Image", MimeTypeUtils.getReadableType("image/webp", "webp"))
        assertEquals("Markdown File", MimeTypeUtils.getReadableType("text/markdown", "md"))
        assertEquals("Unsupported Document", MimeTypeUtils.getReadableType("application/zip", "zip"))
    }

    @Test
    fun testIsImage() {
        assertTrue(MimeTypeUtils.isImage("image/jpeg"))
        assertTrue(MimeTypeUtils.isImage("image/png"))
        assertFalse(MimeTypeUtils.isImage("application/pdf"))
        assertFalse(MimeTypeUtils.isImage(null))
    }
}

