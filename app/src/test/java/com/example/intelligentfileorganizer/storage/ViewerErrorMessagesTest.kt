package com.example.intelligentfileorganizer.storage

import java.io.FileNotFoundException
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Test

class ViewerErrorMessagesTest {

    @Test
    fun missingImageUriProducesActionableMessage() {
        assertEquals(
            "The file is no longer available. Re-import it and try again.",
            viewerErrorMessage(FileNotFoundException(), FilePreviewKind.IMAGE)
        )
    }

    @Test
    fun revokedUriPermissionIsReportedClearly() {
        assertEquals(
            "File access was denied or revoked. Re-import the file or grant access again.",
            viewerErrorMessage(SecurityException(), FilePreviewKind.PDF)
        )
    }

    @Test
    fun passwordProtectedPdfIsNotReportedAsCorrupt() {
        assertEquals(
            "This document is password-protected. FileLens cannot open protected documents.",
            viewerErrorMessage(IllegalArgumentException("Password required"), FilePreviewKind.PDF)
        )
    }

    @Test
    fun officeSizeLimitHasActionableMessage() {
        assertEquals(
            "This file is larger than FileLens's safe preview limit.",
            viewerErrorMessage(IOException("The document exceeds the viewer's size limit."), FilePreviewKind.WORD)
        )
    }

    @Test
    fun lowMemoryPdfFailureHasSpecificMessage() {
        assertEquals(
            "There is not enough memory to display this PDF page.",
            viewerErrorMessage(OutOfMemoryError(), FilePreviewKind.PDF)
        )
    }

    @Test
    fun insufficientCacheStorageIsNotReportedAsACorruptPdf() {
        assertEquals(
            "There is not enough device storage to prepare this document for viewing.",
            viewerErrorMessage(IOException("No space left on device"), FilePreviewKind.PDF)
        )
    }
}
