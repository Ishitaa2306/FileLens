package com.example.intelligentfileorganizer.util

import java.text.DecimalFormat
import java.util.Locale

object FileNameUtils {

    private val ILLEGAL_CHARS = Regex("[\\\\/:*?\"<>|\\x00-\\x1F]")

    fun sanitizeFileName(name: String, fallback: String = "file"): String {
        val cleaned = name.replace(ILLEGAL_CHARS, "_").trim()
        return if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") {
            fallback
        } else {
            cleaned
        }
    }

    fun extractExtension(fileName: String): String {
        val lastDot = fileName.lastIndexOf('.')
        return if (lastDot > 0 && lastDot < fileName.length - 1) {
            fileName.substring(lastDot + 1).lowercase(Locale.ROOT)
        } else {
            ""
        }
    }

    fun stripExtension(fileName: String): String {
        val lastDot = fileName.lastIndexOf('.')
        return if (lastDot > 0) {
            fileName.substring(0, lastDot)
        } else {
            fileName
        }
    }

    fun ensureExtension(baseName: String, requiredExtension: String): String {
        if (requiredExtension.isBlank()) return baseName
        val normalizedExt = requiredExtension.trimStart('.').lowercase(Locale.ROOT)
        val currentExt = extractExtension(baseName)
        return if (currentExt.equals(normalizedExt, ignoreCase = true)) {
            baseName
        } else {
            "$baseName.$normalizedExt"
        }
    }

    fun generateUniqueName(desiredName: String, existingNames: Set<String>): String {
        if (!existingNames.contains(desiredName)) {
            return desiredName
        }
        val ext = extractExtension(desiredName)
        val base = stripExtension(desiredName)
        var counter = 1
        while (true) {
            val candidate = if (ext.isNotEmpty()) {
                "$base ($counter).$ext"
            } else {
                "$base ($counter)"
            }
            if (!existingNames.contains(candidate)) {
                return candidate
            }
            counter++
        }
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        val digitGroups = (Math.log10(bytes.toDouble()) / Math.log10(1024.0)).toInt().coerceIn(0, units.size - 1)
        val value = bytes / Math.pow(1024.0, digitGroups.toDouble())
        val df = DecimalFormat("#,##0.#")
        return "${df.format(value)} ${units[digitGroups]}"
    }

    private val UUID_BASE_REGEX = Regex(
        "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$"
    )
    private val HEX_HASH_REGEX = Regex("^[0-9a-fA-F]{24,}$")
    private val PROVIDER_PREFIX_REGEX = Regex("^(msf|document|raw|primary|image|video|audio):.*$", RegexOption.IGNORE_CASE)

    fun isOpaqueIdentifier(name: String?): Boolean {
        if (name.isNullOrBlank()) return true
        val trimmed = name.trim()
        if (PROVIDER_PREFIX_REGEX.matches(trimmed)) return true
        val base = stripExtension(trimmed).trim()
        if (base.isEmpty()) return true
        return UUID_BASE_REGEX.matches(base) || HEX_HASH_REGEX.matches(base)
    }

    /**
     * Resolves the best human-readable filename for UI presentation without altering database identifiers.
     */
    fun displayFileName(
        storedName: String,
        originalName: String? = null,
        mimeType: String? = null,
        extension: String? = null
    ): String {
        val candidate = storedName.trim()
        if (candidate.isNotEmpty() && !isOpaqueIdentifier(candidate)) {
            return candidate
        }
        val original = originalName?.trim().orEmpty()
        if (original.isNotEmpty() && !isOpaqueIdentifier(original)) {
            return original
        }
        if (candidate.isNotEmpty()) {
            val ext = extension?.trimStart('.')?.takeIf { it.isNotEmpty() }
                ?: extractExtension(candidate).takeIf { it.isNotEmpty() }
                ?: extensionForMimeType(mimeType)
            val label = MimeTypeUtils.getReadableType(mimeType, ext)
                .takeIf { it != "Unsupported Document" }
                ?: "Document"
            val shortTag = stripExtension(candidate).take(8)
            return if (ext.isNotEmpty()) "$label ($shortTag).$ext" else "$label ($shortTag)"
        }
        return "Untitled Document"
    }

    fun extensionForMimeType(mimeType: String?): String = when (mimeType?.lowercase(Locale.ROOT)) {
        MimeTypeUtils.MIME_PDF -> "pdf"
        MimeTypeUtils.MIME_DOC -> "doc"
        MimeTypeUtils.MIME_DOCX -> "docx"
        MimeTypeUtils.MIME_XLS -> "xls"
        MimeTypeUtils.MIME_XLSX -> "xlsx"
        MimeTypeUtils.MIME_PPT -> "ppt"
        MimeTypeUtils.MIME_PPTX -> "pptx"
        MimeTypeUtils.MIME_JPEG -> "jpg"
        MimeTypeUtils.MIME_PNG -> "png"
        MimeTypeUtils.MIME_WEBP -> "webp"
        MimeTypeUtils.MIME_TEXT -> "txt"
        MimeTypeUtils.MIME_CSV -> "csv"
        MimeTypeUtils.MIME_MARKDOWN -> "md"
        else -> ""
    }

    /**
     * Converts a SAF tree URI into a clean, readable storage path for display.
     */
    fun formatReadableTreeUri(treeUri: String?): String? {
        if (treeUri.isNullOrBlank()) return null
        return try {
            val decoded = java.net.URLDecoder.decode(treeUri, "UTF-8")
            val treeSegment = decoded.substringAfter("/tree/", missingDelimiterValue = decoded)
                .substringBefore("/document/")
            val readable = when {
                treeSegment.startsWith("primary:", ignoreCase = true) ->
                    treeSegment.removePrefix("primary:").trimStart('/')
                treeSegment.contains(":") ->
                    treeSegment.substringAfter(':').trimStart('/')
                else -> treeSegment.trimStart('/')
            }
            if (readable.isBlank()) "Selected Storage" else readable.replace("/", " › ")
        } catch (_: Exception) {
            null
        }
    }
}

