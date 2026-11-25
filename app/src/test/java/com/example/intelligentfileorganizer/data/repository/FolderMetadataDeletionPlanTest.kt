package com.example.intelligentfileorganizer.data.repository

import com.example.intelligentfileorganizer.data.local.entity.FileEntity
import com.example.intelligentfileorganizer.data.local.entity.FolderEntity
import com.example.intelligentfileorganizer.storage.SafFolderDeletionReport
import com.example.intelligentfileorganizer.storage.SafFolderSummary
import org.junit.Assert.assertEquals
import org.junit.Test

class FolderMetadataDeletionPlanTest {

    @Test
    fun partialStorageDeletionRemovesOnlyConfirmedDocumentsAndTheirMetadata() {
        val folders = listOf(
            folder(1, null, "root-uri"),
            folder(2, 1, "nested-uri"),
            folder(3, 2, "deep-uri")
        )
        val files = listOf(
            file(11, 1, "root-file-uri"),
            file(12, 2, "nested-file-uri"),
            file(13, 3, "deep-file-uri")
        )
        val report = SafFolderDeletionReport(
            rootUri = "root-uri",
            summary = SafFolderSummary(3, 2),
            deletedFileUris = setOf("root-file-uri"),
            deletedFolderUris = emptySet(),
            failedUris = setOf("blocked-uri")
        )

        val plan = createFolderMetadataDeletionPlan(1, folders, files, report)

        assertEquals(emptySet<Long>(), plan.folderIds)
        assertEquals(emptySet<Long>(), plan.folderRootsToDelete)
        assertEquals(setOf(11L), plan.fileIds)
    }

    @Test
    fun confirmedNestedFolderDeletionRemovesItsDescendantRecordsOnly() {
        val folders = listOf(
            folder(1, null, "root-uri"),
            folder(2, 1, "nested-uri"),
            folder(3, 2, "deep-uri")
        )
        val files = listOf(
            file(11, 1, "root-file-uri"),
            file(12, 2, "nested-file-uri"),
            file(13, 3, "deep-file-uri")
        )
        val report = SafFolderDeletionReport(
            rootUri = "root-uri",
            summary = SafFolderSummary(3, 2),
            deletedFileUris = setOf("nested-file-uri", "deep-file-uri"),
            deletedFolderUris = setOf("nested-uri", "deep-uri"),
            failedUris = emptySet()
        )

        val plan = createFolderMetadataDeletionPlan(1, folders, files, report)

        assertEquals(setOf(2L, 3L), plan.folderIds)
        assertEquals(setOf(2L, 3L), plan.folderRootsToDelete)
        assertEquals(setOf(12L, 13L), plan.fileIds)
    }

    private fun folder(id: Long, parentId: Long?, uri: String) = FolderEntity(
        id = id,
        name = "folder-$id",
        parentId = parentId,
        documentId = uri,
        documentUri = uri
    )

    private fun file(id: Long, folderId: Long, uri: String) = FileEntity(
        id = id,
        originalName = "file-$id",
        storedName = "file-$id.txt",
        mimeType = "text/plain",
        extension = "txt",
        sizeBytes = 10,
        documentUri = uri,
        documentId = uri,
        folderId = folderId
    )
}
