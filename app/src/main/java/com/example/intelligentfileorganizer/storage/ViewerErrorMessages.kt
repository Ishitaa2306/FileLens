package com.example.intelligentfileorganizer.storage

import java.io.FileNotFoundException

fun viewerErrorMessage(error: Throwable, kind: FilePreviewKind): String {
    val causes = generateSequence(error) { it.cause }.toList()
    val description = causes.joinToString(" ") { it.message.orEmpty() }.lowercase()

    return when {
        description.contains("password") || description.contains("encrypted") ->
            "This document is password-protected. FileLens cannot open protected documents."
        description.contains("no space left") || description.contains("not enough space") ->
            "There is not enough device storage to prepare this document for viewing."
        description.contains("size limit") ->
            "This file is larger than FileLens's safe preview limit."
        causes.any { it is SecurityException } ->
            "File access was denied or revoked. Re-import the file or grant access again."
        causes.any { it is FileNotFoundException } ->
            "The file is no longer available. Re-import it and try again."
        causes.any { it is OutOfMemoryError } ->
            when (kind) {
                FilePreviewKind.PDF -> "There is not enough memory to display this PDF page."
                FilePreviewKind.IMAGE -> "This image is too large to display safely."
                FilePreviewKind.WORD -> "There is not enough memory to render this Word document."
                FilePreviewKind.SPREADSHEET -> "There is not enough memory to render this spreadsheet."
                FilePreviewKind.PRESENTATION -> "There is not enough memory to render this presentation."
                else -> "There is not enough memory to preview this file."
            }
        else -> when (kind) {
            FilePreviewKind.PDF ->
                "This PDF could not be rendered. It may be damaged or use an unsupported format."
            FilePreviewKind.IMAGE ->
                "This image could not be decoded. It may be damaged or use an unsupported format."
            FilePreviewKind.WORD ->
                "This Word document could not be rendered. It may be damaged or password-protected."
            FilePreviewKind.SPREADSHEET ->
                "This spreadsheet could not be rendered. It may be damaged or password-protected."
            FilePreviewKind.PRESENTATION ->
                "This presentation could not be rendered. It may be damaged or password-protected."
            else -> "This file could not be previewed."
        }
    }
}
