package com.example.intelligentfileorganizer.domain.analyzer

import android.net.Uri
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.util.zip.ZipInputStream

class SupplementalTextExtractor(private val openInputStream: (Uri) -> InputStream?) {
    suspend fun extract(uri: Uri, mimeType: String, extension: String): DocumentAnalysisResult? =
        withContext(Dispatchers.IO) {
            val normalizedExtension = extension.ifBlank {
                when (mimeType) {
                    "text/csv" -> "csv"
                    "text/markdown" -> "md"
                    "text/plain" -> "txt"
                    else -> ""
                }
            }.lowercase()
            when (normalizedExtension) {
                "txt", "csv", "log", "md" -> openInputStream(uri)?.use(::extractPlainText)
                "docx" -> openInputStream(uri)?.use(::extractDocx)
                else -> null
            }
        }

    private fun extractPlainText(input: InputStream): DocumentAnalysisResult {
        val text = input.reader(Charsets.UTF_8).use { reader ->
            val buffer = CharArray(8 * 1024)
            val output = StringBuilder()
            while (output.length <= MAX_CHARACTERS) {
                val remaining = MAX_CHARACTERS + 1 - output.length
                val count = reader.read(buffer, 0, minOf(buffer.size, remaining))
                if (count < 0) break
                output.append(buffer, 0, count)
            }
            output.toString()
        }
        return resultFor(text)
    }

    private fun extractDoc(input: InputStream): DocumentAnalysisResult {
        val bytes = input.readBytes()
        val text = buildString {
            var i = 0
            val len = bytes.size
            while (i < len && length <= MAX_CHARACTERS) {
                val b = bytes[i].toInt() and 0xFF
                if (b in 0x20..0x7E || b == 0x0A || b == 0x0D || b == 0x09) {
                    if (b == 0x0D || b == 0x0A) {
                        if (isNotEmpty() && last() != '\n') append('\n')
                    } else if (b == 0x09) {
                        append("    ")
                    } else {
                        append(b.toChar())
                    }
                    i++
                } else if (i + 1 < len && bytes[i + 1].toInt() == 0 && b in 0x20..0x7E) {
                    append(b.toChar())
                    i += 2
                } else {
                    i++
                }
            }
        }.split('\n')
            .map { it.trim() }
            .filter { line -> line.count { it.isLetterOrDigit() } >= 2 }
            .joinToString("\n")

        return resultFor(text)
    }

    private fun extractDocx(input: InputStream): DocumentAnalysisResult? {
        val text = ZipInputStream(input).use zipUse@ { zip ->
                var inspectedBytes = 0L
                var entryCount = 0
                while (entryCount++ < MAX_ARCHIVE_ENTRIES) {
                    val entry = zip.nextEntry ?: break
                    if (entry.isDirectory) continue
                    if (entry.name == DOCX_DOCUMENT_ENTRY) {
                        return@zipUse extractWordXml(zip)
                    }
                    val discardBuffer = ByteArray(8 * 1024)
                    while (true) {
                        val count = zip.read(discardBuffer)
                        if (count < 0) break
                        inspectedBytes += count
                        if (inspectedBytes > MAX_ARCHIVE_INSPECTED_BYTES) return@zipUse null
                    }
                }
                null
            } ?: return null
        return resultFor(text)
    }

    private fun extractWordXml(input: InputStream): String {
        val parser = Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
            setInput(input, "UTF-8")
        }
        val text = StringBuilder()
        var insideText = false
        while (parser.eventType != XmlPullParser.END_DOCUMENT &&
            text.length <= MAX_CHARACTERS
        ) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "p" -> {
                        if (text.isNotEmpty() && text.last() != '\n') text.append('\n')
                    }
                    "t" -> insideText = true
                    "tab" -> text.append('\t')
                    "br" -> text.append('\n')
                }
                XmlPullParser.END_TAG -> if (parser.name == "t") {
                    insideText = false
                }
                XmlPullParser.TEXT -> if (insideText && parser.text.isNotBlank()) {
                    val remaining = MAX_CHARACTERS + 1 - text.length
                    text.append(parser.text.take(remaining))
                }
            }
            parser.next()
        }
        return text.toString()
    }

    private fun resultFor(text: String): DocumentAnalysisResult {
        val bounded = text.take(MAX_CHARACTERS)
        val truncated = text.length > MAX_CHARACTERS
        return DocumentAnalysisResult(
            extractedText = bounded,
            source = DocumentExtractionSource.UNSPECIFIED,
            status = if (bounded.isBlank()) DocumentAnalysisStatus.EMPTY else DocumentAnalysisStatus.SUCCESS,
            pageCount = 1,
            totalPages = 1,
            truncated = truncated,
            truncatedByCharacterLimit = truncated,
            characterCount = bounded.length,
            errorMessage = if (truncated) {
                "Text extraction reached the 200,000 character safety limit."
            } else null
        )
    }

    companion object {
        private const val DOCX_DOCUMENT_ENTRY = "word/document.xml"
        private const val MAX_CHARACTERS = 200_000
        private const val MAX_ARCHIVE_ENTRIES = 1_000
        private const val MAX_ARCHIVE_INSPECTED_BYTES = 20L * 1024 * 1024
    }
}
