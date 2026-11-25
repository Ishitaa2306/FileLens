package com.example.intelligentfileorganizer.storage

import java.security.MessageDigest

data class SafFolderSummary(
    val fileCount: Int,
    val nestedFolderCount: Int,
    val contentFingerprint: String = ""
)

data class SafFolderDeletionReport(
    val rootUri: String,
    val summary: SafFolderSummary,
    val deletedFileUris: Set<String>,
    val deletedFolderUris: Set<String>,
    val failedUris: Set<String>,
    val contentsChanged: Boolean = false
) {
    val rootDeleted: Boolean
        get() = deletedFolderUris.contains(rootUri)
}

internal data class SafDeletionNode(
    val uri: String,
    val parentUri: String?,
    val isDirectory: Boolean,
    val isReadable: Boolean = true,
    val canDelete: Boolean = true
)

internal fun validateSafDeletionTree(nodes: List<SafDeletionNode>): String? {
    if (nodes.isEmpty() || nodes.first().parentUri != null || !nodes.first().isDirectory) {
        return "The selected folder is inaccessible."
    }
    val nodesByUri = nodes.associateBy { it.uri }
    if (nodesByUri.size != nodes.size) return "The document provider returned repeated items."
    for (node in nodes) {
        if (node.isDirectory && !node.isReadable) return "A nested folder cannot be read."
        if (!node.canDelete) return "A folder item cannot be deleted with the current storage permission."
        if (node.parentUri != null && nodesByUri[node.parentUri]?.isDirectory != true) {
            return "A folder item no longer has an accessible parent."
        }
    }
    return null
}

internal fun summarizeSafTree(nodes: List<SafDeletionNode>): SafFolderSummary {
    require(validateSafDeletionTree(nodes) == null)
    val digest = MessageDigest.getInstance("SHA-256")
    nodes.sortedBy { it.uri }.forEach { node ->
        digest.update(if (node.isDirectory) 1.toByte() else 0.toByte())
        digest.update(node.uri.toByteArray(Charsets.UTF_8))
        digest.update(0.toByte())
    }
    return SafFolderSummary(
        fileCount = nodes.count { !it.isDirectory },
        nestedFolderCount = nodes.count { it.isDirectory } - 1,
        contentFingerprint = digest.digest().joinToString("") { byte ->
            (byte.toInt() and 0xFF).toString(16).padStart(2, '0')
        }
    )
}

internal fun executeSafFolderDeletion(
    nodes: List<SafDeletionNode>,
    expectedSummary: SafFolderSummary,
    deleteDocument: (SafDeletionNode) -> Boolean
): SafFolderDeletionReport {
    require(validateSafDeletionTree(nodes) == null)
    val rootUri = nodes.first().uri
    val actualSummary = summarizeSafTree(nodes)
    if (actualSummary != expectedSummary) {
        return SafFolderDeletionReport(
            rootUri = rootUri,
            summary = actualSummary,
            deletedFileUris = emptySet(),
            deletedFolderUris = emptySet(),
            failedUris = emptySet(),
            contentsChanged = true
        )
    }

    val nodeByUri = nodes.associateBy { it.uri }
    val blockedFolders = mutableSetOf<String>()
    val deletedFiles = mutableSetOf<String>()
    val deletedFolders = mutableSetOf<String>()
    val failures = mutableSetOf<String>()

    for (node in nodes.asReversed()) {
        if (node.isDirectory && node.uri in blockedFolders) {
            failures.add(node.uri)
            node.parentUri?.let { blockAncestors(it, nodeByUri, blockedFolders) }
            continue
        }

        val deleted = try {
            deleteDocument(node)
        } catch (_: Exception) {
            false
        }
        if (deleted) {
            if (node.isDirectory) deletedFolders.add(node.uri) else deletedFiles.add(node.uri)
        } else {
            failures.add(node.uri)
            node.parentUri?.let { blockAncestors(it, nodeByUri, blockedFolders) }
        }
    }

    return SafFolderDeletionReport(
        rootUri = rootUri,
        summary = actualSummary,
        deletedFileUris = deletedFiles,
        deletedFolderUris = deletedFolders,
        failedUris = failures
    )
}

private fun blockAncestors(
    startUri: String,
    nodesByUri: Map<String, SafDeletionNode>,
    blockedFolders: MutableSet<String>
) {
    var uri: String? = startUri
    while (uri != null) {
        blockedFolders.add(uri)
        uri = nodesByUri[uri]?.parentUri
    }
}
