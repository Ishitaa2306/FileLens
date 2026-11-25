package com.example.intelligentfileorganizer.domain.analyzer

import android.net.Uri
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SupplementalTextExtractorTest {
    @Test
    fun plainTextKeepsParagraphBreaksAndPunctuation() = runBlocking {
        val uri = Uri.parse("content://test/document.txt")
        val extractor = SupplementalTextExtractor {
            ByteArrayInputStream("First paragraph.\n\nSecond, with punctuation!".toByteArray())
        }

        val result = extractor.extract(uri, "text/plain", "txt")

        assertEquals(
            "First paragraph.\n\nSecond, with punctuation!",
            result?.extractedText
        )
        assertEquals(DocumentAnalysisStatus.SUCCESS, result?.status)
        assertFalse(result?.truncated ?: true)
    }

    @Test
    fun docxExtractionPreservesParagraphBoundaries() = runBlocking {
        val uri = Uri.parse("content://test/research.docx")
        val extractor = SupplementalTextExtractor { ByteArrayInputStream(docxBytes()) }

        val result = extractor.extract(uri, "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "docx")

        assertEquals("First paragraph.\nSecond paragraph.", result?.extractedText)
        assertEquals(DocumentAnalysisStatus.SUCCESS, result?.status)
    }

    @Test
    fun plainTextIsBoundedAndReportsTruncation() = runBlocking {
        val uri = Uri.parse("content://test/large.txt")
        val extractor = SupplementalTextExtractor {
            ByteArrayInputStream("x".repeat(200_001).toByteArray())
        }

        val result = extractor.extract(uri, "text/plain", "txt")

        assertNotNull(result)
        assertEquals(200_000, result?.characterCount)
        assertTrue(result?.truncated == true)
        assertTrue(result?.truncatedByCharacterLimit == true)
        assertEquals(200_000, result?.extractedText?.length)
    }

    @Test
    fun unsupportedLegacyWordDocumentHasNoSupplementalExtractor() = runBlocking {
        val extractor = SupplementalTextExtractor { error("Unsupported formats must not be opened.") }

        assertNull(extractor.extract(Uri.parse("content://test/legacy.doc"), "application/msword", "doc"))
    }

    private fun docxBytes(): ByteArray {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p><w:r><w:t>First paragraph.</w:t></w:r></w:p>
                <w:p><w:r><w:t>Second paragraph.</w:t></w:r></w:p>
              </w:body>
            </w:document>
        """.trimIndent()
        return ByteArrayOutputStream().use { output ->
            ZipOutputStream(output).use { zip ->
                zip.putNextEntry(ZipEntry("word/document.xml"))
                zip.write(xml.toByteArray())
                zip.closeEntry()
            }
            output.toByteArray()
        }
    }
}
