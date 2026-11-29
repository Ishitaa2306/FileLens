package com.example.intelligentfileorganizer.storage

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WordDocumentPdfConverterTest {

    @Test
    fun convertsDocxToPdfSuccessfully() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempDocx = File.createTempFile("sample-word-", ".docx", context.cacheDir)
        val tempPdf = File.createTempFile("converted-word-", ".pdf", context.cacheDir)

        try {
            ZipOutputStream(FileOutputStream(tempDocx)).use { zos ->
                zos.putNextEntry(ZipEntry("[Content_Types].xml"))
                zos.write("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
</Types>""".toByteArray())
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("word/document.xml"))
                zos.write("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
<w:body>
<w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>Project Report</w:t></w:r></w:p>
<w:p><w:r><w:rPr><w:b/></w:rPr><w:t>Overview:</w:t></w:r><w:r><w:t> This is a test document demonstrating Word conversion.</w:t></w:r></w:p>
</w:body>
</w:document>""".toByteArray())
                zos.closeEntry()
            }

            WordDocumentPdfConverter.convertToPdf(tempDocx, tempPdf, "Sample.docx")

            assertTrue(tempPdf.exists())
            assertTrue(tempPdf.length() > 0)

            // Verify it has standard PDF header
            val header = tempPdf.readBytes().take(5).toByteArray().toString(Charsets.US_ASCII)
            assertTrue(header.startsWith("%PDF"))
        } finally {
            tempDocx.delete()
            tempPdf.delete()
        }
    }

    @Test
    fun convertsDocToPdfSuccessfully() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempDoc = File.createTempFile("sample-legacy-", ".doc", context.cacheDir)
        val tempPdf = File.createTempFile("converted-doc-", ".pdf", context.cacheDir)

        try {
            FileOutputStream(tempDoc).use { fos ->
                fos.write("Title: Legacy Word Document\nThis document contains plain text from a legacy binary word format.\nParagraph two.".toByteArray())
            }

            WordDocumentPdfConverter.convertToPdf(tempDoc, tempPdf, "Legacy.doc")

            assertTrue(tempPdf.exists())
            assertTrue(tempPdf.length() > 0)

            val header = tempPdf.readBytes().take(5).toByteArray().toString(Charsets.US_ASCII)
            assertTrue(header.startsWith("%PDF"))
        } finally {
            tempDoc.delete()
            tempPdf.delete()
        }
    }
}
