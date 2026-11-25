package com.example.intelligentfileorganizer.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafFolderDeletionTest {

    @Test
    fun summaryCountsAllFilesAndNestedFolders() {
        val summary = summarizeSafTree(deletionTree())

        assertEquals(2, summary.fileCount)
        assertEquals(1, summary.nestedFolderCount)
        assertTrue(summary.contentFingerprint.isNotBlank())
    }

    @Test
    fun deletionRemovesChildrenBeforeTheirParentFolders() {
        val deletionOrder = mutableListOf<String>()
        val nodes = deletionTree()
        val report = executeSafFolderDeletion(
            nodes = nodes,
            expectedSummary = summarizeSafTree(nodes)
        ) { node ->
            deletionOrder.add(node.uri)
            true
        }

        assertEquals(listOf("root-file", "nested-file", "nested", "root"), deletionOrder)
        assertTrue(report.rootDeleted)
        assertTrue(report.failedUris.isEmpty())
    }

    @Test
    fun partialFailurePreservesEveryAncestorFolderAndReportsFailedItems() {
        val attemptedDeletes = mutableListOf<String>()
        val nodes = deletionTree()
        val report = executeSafFolderDeletion(
            nodes = nodes,
            expectedSummary = summarizeSafTree(nodes)
        ) { node ->
            attemptedDeletes.add(node.uri)
            node.uri != "nested-file"
        }

        assertEquals(listOf("root-file", "nested-file"), attemptedDeletes)
        assertEquals(setOf("root-file"), report.deletedFileUris)
        assertEquals(setOf("nested-file", "nested", "root"), report.failedUris)
        assertFalse(report.rootDeleted)
    }

    @Test
    fun changedContentsAbortBeforeDeletingAnyDocument() {
        var deletionAttempted = false
        val confirmedNodes = listOf(
            SafDeletionNode("root", null, isDirectory = true),
            SafDeletionNode("original-file", "root", isDirectory = false)
        )
        val actualNodes = listOf(
            SafDeletionNode("root", null, isDirectory = true),
            SafDeletionNode("replacement-file", "root", isDirectory = false)
        )
        val report = executeSafFolderDeletion(
            nodes = actualNodes,
            expectedSummary = summarizeSafTree(confirmedNodes)
        ) {
            deletionAttempted = true
            true
        }

        assertTrue(report.contentsChanged)
        assertFalse(deletionAttempted)
    }

    @Test
    fun inaccessibleOrNonDeletableTreeFailsValidation() {
        assertEquals(
            "A nested folder cannot be read.",
            validateSafDeletionTree(
                listOf(
                    SafDeletionNode("root", null, isDirectory = true),
                    SafDeletionNode(
                        "nested",
                        "root",
                        isDirectory = true,
                        isReadable = false
                    )
                )
            )
        )
        assertEquals(
            "A folder item cannot be deleted with the current storage permission.",
            validateSafDeletionTree(
                listOf(
                    SafDeletionNode("root", null, isDirectory = true),
                    SafDeletionNode(
                        "file",
                        "root",
                        isDirectory = false,
                        canDelete = false
                    )
                )
            )
        )
    }

    private fun deletionTree() = listOf(
        SafDeletionNode("root", null, isDirectory = true),
        SafDeletionNode("nested", "root", isDirectory = true),
        SafDeletionNode("nested-file", "nested", isDirectory = false),
        SafDeletionNode("root-file", "root", isDirectory = false)
    )
}
