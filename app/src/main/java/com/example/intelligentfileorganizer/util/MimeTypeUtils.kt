package com.example.intelligentfileorganizer.util

object MimeTypeUtils {
    const val MIME_PDF = "application/pdf"
    const val MIME_DOC = "application/msword"
    const val MIME_DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    const val MIME_XLS = "application/vnd.ms-excel"
    const val MIME_XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    const val MIME_PPT = "application/vnd.ms-powerpoint"
    const val MIME_PPTX = "application/vnd.openxmlformats-officedocument.presentationml.presentation"
    const val MIME_JPEG = "image/jpeg"
    const val MIME_PNG = "image/png"
    const val MIME_WEBP = "image/webp"
    const val MIME_TEXT = "text/plain"
    const val MIME_CSV = "text/csv"
    const val MIME_MARKDOWN = "text/markdown"

    val SUPPORTED_MIME_TYPES = setOf(
        MIME_PDF,
        MIME_DOC,
        MIME_DOCX,
        MIME_JPEG,
        MIME_PNG,
        MIME_WEBP,
        MIME_TEXT,
        MIME_CSV,
        MIME_MARKDOWN
    )

    fun isSupported(mimeType: String?, filename: String? = null): Boolean {
        if (mimeType != null && SUPPORTED_MIME_TYPES.contains(mimeType.lowercase())) {
            return true
        }
        val ext = filename?.substringAfterLast('.', "")?.lowercase() ?: ""
        return when (ext) {
            "pdf", "doc", "docx", "jpg", "jpeg", "png", "webp", "txt", "csv", "log", "md" -> true
            else -> false
        }
    }

    fun isSupportedForImport(mimeType: String?, filename: String? = null): Boolean {
        if (isSupported(mimeType, filename)) return true
        if (mimeType != null && mimeType.lowercase() in OFFICE_MIME_TYPES) return true
        val ext = filename?.substringAfterLast('.', "")?.lowercase() ?: ""
        return ext in OFFICE_EXTENSIONS
    }

    fun resolveMimeType(declaredMime: String?, filename: String?): String {
        if (!declaredMime.isNullOrBlank() && declaredMime != "application/octet-stream") {
            return declaredMime
        }
        val ext = filename?.substringAfterLast('.', "")?.lowercase() ?: ""
        return when (ext) {
            "pdf" -> MIME_PDF
            "doc" -> MIME_DOC
            "docx" -> MIME_DOCX
            "xls" -> MIME_XLS
            "xlsx" -> MIME_XLSX
            "ppt" -> MIME_PPT
            "pptx" -> MIME_PPTX
            "jpg", "jpeg" -> MIME_JPEG
            "png" -> MIME_PNG
            "webp" -> MIME_WEBP
            "txt", "log" -> MIME_TEXT
            "csv" -> MIME_CSV
            "md" -> MIME_MARKDOWN
            else -> declaredMime ?: "application/octet-stream"
        }
    }

    fun getReadableType(mimeType: String?, extension: String?): String {
        return when {
            mimeType == MIME_PDF || extension.equals("pdf", ignoreCase = true) -> "PDF Document"
            mimeType == MIME_DOC || extension.equals("doc", ignoreCase = true) -> "Word Document (DOC)"
            mimeType == MIME_DOCX || extension.equals("docx", ignoreCase = true) -> "Word Document (DOCX)"
            mimeType == MIME_XLS || extension.equals("xls", ignoreCase = true) -> "Excel Workbook (XLS)"
            mimeType == MIME_XLSX || extension.equals("xlsx", ignoreCase = true) -> "Excel Workbook (XLSX)"
            mimeType == MIME_PPT || extension.equals("ppt", ignoreCase = true) -> "PowerPoint Presentation (PPT)"
            mimeType == MIME_PPTX || extension.equals("pptx", ignoreCase = true) -> "PowerPoint Presentation (PPTX)"
            mimeType == MIME_JPEG || extension.equals("jpg", ignoreCase = true) || extension.equals("jpeg", ignoreCase = true) -> "JPEG Image"
            mimeType == MIME_PNG || extension.equals("png", ignoreCase = true) -> "PNG Image"
            mimeType == MIME_WEBP || extension.equals("webp", ignoreCase = true) -> "WebP Image"
            extension.equals("txt", ignoreCase = true) -> "Text File"
            extension.equals("csv", ignoreCase = true) -> "CSV File"
            extension.equals("log", ignoreCase = true) -> "Log File"
            extension.equals("md", ignoreCase = true) -> "Markdown File"
            else -> "Unsupported Document"
        }
    }

    fun isImage(mimeType: String?): Boolean {
        return mimeType?.startsWith("image/") == true
    }

    private val OFFICE_MIME_TYPES = setOf(MIME_XLS, MIME_XLSX, MIME_PPT, MIME_PPTX)
    private val OFFICE_EXTENSIONS = setOf("xls", "xlsx", "ppt", "pptx")
}

