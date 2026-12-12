package com.example.intelligentfileorganizer.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.example.intelligentfileorganizer.util.AppResult
import com.example.intelligentfileorganizer.util.FileNameUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

open class SafStorageManager(private val context: Context) : FileMoveStorage {

    companion object {
        const val ROOT_DIRECTORY_NAME = "Intelligent File Organizer"
        const val RECYCLE_BIN_FOLDER_NAME = "Recycle Bin"
    }

    /**
     * Gets or creates the Recycle Bin directory inside the app root directory.
     */
    open suspend fun getOrCreateRecycleBinDirectory(treeUri: Uri): AppResult<DocumentFile> = withContext(Dispatchers.IO) {
        when (val rootResult = getOrCreateAppRootDirectory(treeUri)) {
            is AppResult.Success -> {
                val rootDoc = rootResult.data
                val existing = rootDoc.findFile(RECYCLE_BIN_FOLDER_NAME)
                if (existing != null && existing.isDirectory) {
                    AppResult.Success(existing)
                } else {
                    val created = rootDoc.createDirectory(RECYCLE_BIN_FOLDER_NAME)
                    if (created != null) {
                        AppResult.Success(created)
                    } else {
                        AppResult.Error("Failed to create '$RECYCLE_BIN_FOLDER_NAME' directory in File Organizer.")
                    }
                }
            }
            is AppResult.Error -> AppResult.Error(rootResult.message, rootResult.cause)
            AppResult.Loading -> AppResult.Error("Storage is currently busy.")
        }
    }

    /**
     * Persists URI read/write permissions for the user-selected folder tree.
     */
    open fun takePersistablePermissions(treeUri: Uri): Boolean {
        return try {
            val takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(treeUri, takeFlags)
            true
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Checks if persisted permissions are still valid.
     */
    open fun hasValidPermission(treeUri: Uri): Boolean {
        val permissions = context.contentResolver.persistedUriPermissions
        for (perm in permissions) {
            if (perm.uri == treeUri && perm.isWritePermission && perm.isReadPermission) {
                val doc = DocumentFile.fromTreeUri(context, treeUri)
                return doc != null && doc.exists() && doc.canWrite()
            }
        }
        return false
    }

    /**
     * Ensures the "Intelligent File Organizer" root directory exists in the selected tree.
     * Returns its DocumentFile and content URI.
     */
    open suspend fun getOrCreateAppRootDirectory(treeUri: Uri): AppResult<DocumentFile> = withContext(Dispatchers.IO) {
        try {
            val rootDoc = DocumentFile.fromTreeUri(context, treeUri)
                ?: return@withContext AppResult.Error("Unable to access the selected storage folder.")

            if (!rootDoc.exists() || !rootDoc.canWrite()) {
                return@withContext AppResult.Error("Storage folder is not writable or access was revoked.")
            }

            // Look for existing root folder
            val existingRoot = rootDoc.findFile(ROOT_DIRECTORY_NAME)
            if (existingRoot != null && existingRoot.isDirectory) {
                return@withContext AppResult.Success(existingRoot)
            }

            // Create root folder
            val created = rootDoc.createDirectory(ROOT_DIRECTORY_NAME)
                ?: return@withContext AppResult.Error("Failed to create '$ROOT_DIRECTORY_NAME' directory in Documents.")

            AppResult.Success(created)
        } catch (e: Exception) {
            AppResult.Error("Storage initialization failed: ${e.localizedMessage ?: "Unknown error"}", e)
        }
    }

    /**
     * Creates a subdirectory inside the given parent folder URI.
     */
    open suspend fun createDirectory(parentFolderUri: Uri, folderName: String): AppResult<DocumentFile> = withContext(Dispatchers.IO) {
        try {
            val parentDoc = DocumentFile.fromTreeUri(context, parentFolderUri)
                ?: DocumentFile.fromSingleUri(context, parentFolderUri)
                ?: return@withContext AppResult.Error("Parent folder is inaccessible.")

            val sanitized = FileNameUtils.sanitizeFileName(folderName, fallback = "New Folder")
            val existing = parentDoc.findFile(sanitized)
            if (existing != null && existing.isDirectory) {
                return@withContext AppResult.Success(existing)
            }

            val newDir = parentDoc.createDirectory(sanitized)
                ?: return@withContext AppResult.Error("Could not create directory '$sanitized'. Check storage permissions.")

            AppResult.Success(newDir)
        } catch (e: Exception) {
            AppResult.Error("Directory creation failed: ${e.localizedMessage ?: "Unknown error"}", e)
        }
    }

    /**
     * Copies a file from source URI to the destination folder using streaming.
     * Avoids overwriting by generating a unique name if a duplicate exists.
     */
    override suspend fun saveFileToFolder(
        sourceUri: Uri,
        destinationFolderUri: Uri,
        desiredFileName: String,
        mimeType: String
    ): AppResult<SavedDocumentResult> = withContext(Dispatchers.IO) {
        val destFolderDoc = DocumentFile.fromTreeUri(context, destinationFolderUri)
            ?: DocumentFile.fromSingleUri(context, destinationFolderUri)
            ?: return@withContext AppResult.Error("Destination folder cannot be found.")

        // Collect existing file names in destination to prevent collision
        val existingFiles = destFolderDoc.listFiles().mapNotNull { it.name }.toSet()
        val finalFileName = FileNameUtils.generateUniqueName(desiredFileName, existingFiles)

        var createdDoc: DocumentFile? = null
        try {
            createdDoc = destFolderDoc.createFile(mimeType, finalFileName)
                ?: return@withContext AppResult.Error("Could not create destination file '$finalFileName' via SAF.")

            val targetUri = createdDoc.uri
            var bytesWritten = 0L

            context.contentResolver.openInputStream(sourceUri).use { inStream ->
                if (inStream == null) {
                    throw IOException("Could not open input stream from source file.")
                }
                context.contentResolver.openOutputStream(targetUri, "w").use { outStream ->
                    if (outStream == null) {
                        throw IOException("Could not open output stream to target document.")
                    }
                    val buffer = ByteArray(8192)
                    var read: Int
                    while (inStream.read(buffer).also { read = it } != -1) {
                        outStream.write(buffer, 0, read)
                        bytesWritten += read
                    }
                    outStream.flush()
                }
            }

            val documentId = DocumentsContract.getDocumentId(createdDoc.uri)
                ?: createdDoc.uri.toString()

            AppResult.Success(
                SavedDocumentResult(
                    documentUri = createdDoc.uri,
                    documentId = documentId,
                    storedName = createdDoc.name ?: finalFileName,
                    sizeBytes = bytesWritten
                )
            )
        } catch (e: Exception) {
            // Clean up incomplete file on copy failure
            try {
                createdDoc?.delete()
            } catch (_: Exception) {}
            AppResult.Error("Failed to save file: ${e.localizedMessage ?: "I/O copy failure"}", e)
        }
    }

    /**
     * Renames an existing SAF document or directory.
     */
    open suspend fun renameDocument(documentUri: Uri, newName: String): AppResult<Uri> = withContext(Dispatchers.IO) {
        try {
            val sanitized = FileNameUtils.sanitizeFileName(newName)
            val updatedUri = DocumentsContract.renameDocument(context.contentResolver, documentUri, sanitized)
            if (updatedUri != null) {
                AppResult.Success(updatedUri)
            } else {
                AppResult.Error("Document provider failed to rename item.")
            }
        } catch (e: Exception) {
            AppResult.Error("Rename failed: ${e.localizedMessage ?: "Unknown error"}", e)
        }
    }

    /**
     * Lists direct child entries of a SAF directory URI.
     */
    open suspend fun listDirectoryEntries(directoryUri: Uri): List<SafDirectoryEntry> = withContext(Dispatchers.IO) {
        try {
            val dirDoc = DocumentFile.fromTreeUri(context, directoryUri)
                ?: DocumentFile.fromSingleUri(context, directoryUri)
                ?: return@withContext emptyList()
            if (!dirDoc.exists() || !dirDoc.isDirectory) return@withContext emptyList()
            dirDoc.listFiles().mapNotNull { child ->
                val childName = child.name ?: return@mapNotNull null
                val docId = runCatching { DocumentsContract.getDocumentId(child.uri) }.getOrNull()
                    ?: child.uri.toString()
                SafDirectoryEntry(
                    name = childName,
                    uri = child.uri,
                    documentId = docId,
                    isDirectory = child.isDirectory,
                    sizeBytes = if (child.isDirectory) 0L else child.length()
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Queries live metadata for a SAF document or directory URI if it currently exists.
     */
    open suspend fun getDocumentInfo(documentUri: Uri): SafDirectoryEntry? = withContext(Dispatchers.IO) {
        try {
            val doc = DocumentFile.fromTreeUri(context, documentUri)
                ?: DocumentFile.fromSingleUri(context, documentUri)
                ?: return@withContext null
            if (!doc.exists()) return@withContext null
            val docName = doc.name ?: return@withContext null
            val docId = runCatching { DocumentsContract.getDocumentId(doc.uri) }.getOrNull()
                ?: doc.uri.toString()
            SafDirectoryEntry(
                name = docName,
                uri = doc.uri,
                documentId = docId,
                isDirectory = doc.isDirectory,
                sizeBytes = if (doc.isDirectory) 0L else doc.length()
            )
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Copies a SAF or content URI stream into an app-private file (e.g., private Recycle Bin storage).
     */
    open suspend fun copyToPrivateFile(sourceUri: Uri, targetFile: java.io.File): AppResult<Long> = withContext(Dispatchers.IO) {
        try {
            targetFile.parentFile?.mkdirs()
            var bytesWritten = 0L
            context.contentResolver.openInputStream(sourceUri).use { inStream ->
                if (inStream == null) {
                    return@withContext AppResult.Error("Could not read file contents for Recycle Bin.")
                }
                targetFile.outputStream().use { outStream ->
                    val buffer = ByteArray(8192)
                    var read: Int
                    while (inStream.read(buffer).also { read = it } != -1) {
                        outStream.write(buffer, 0, read)
                        bytesWritten += read
                    }
                    outStream.flush()
                }
            }
            AppResult.Success(bytesWritten)
        } catch (e: Exception) {
            runCatching { if (targetFile.exists()) targetFile.delete() }
            AppResult.Error("Failed to move file to Recycle Bin: ${e.localizedMessage ?: "I/O error"}", e)
        }
    }

    /**
     * Deletes a SAF document (used for rollback or file management).
     */
    override suspend fun deleteDocument(documentUri: Uri): Boolean = withContext(Dispatchers.IO) {
        deleteDocumentBlocking(documentUri)
    }

    open suspend fun previewFolderDeletion(folderUri: Uri): AppResult<SafFolderSummary> =
        withContext(Dispatchers.IO) {
            try {
                val nodes = collectFolderDeletionTree(folderUri)
                AppResult.Success(summarizeSafTree(nodes.map { it.node }))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                AppResult.Error(
                    "Unable to inspect this folder. No contents were deleted: ${e.localizedMessage ?: "Storage access failed."}",
                    e
                )
            }
        }

    open suspend fun deleteFolderRecursively(
        folderUri: Uri,
        expectedSummary: SafFolderSummary
    ): AppResult<SafFolderDeletionReport> = withContext(Dispatchers.IO) {
        try {
            val tree = collectFolderDeletionTree(folderUri)
            val documentsByUri = tree.associate { it.node.uri to it.document }
            val report = executeSafFolderDeletion(
                nodes = tree.map { it.node },
                expectedSummary = expectedSummary
            ) { node ->
                val document = documentsByUri[node.uri]
                    ?: throw IOException("A folder item became unavailable during deletion.")
                deleteDocumentBlocking(document.uri)
            }
            if (report.contentsChanged) {
                AppResult.Error(
                    "The folder contents changed since confirmation. Review the updated contents and confirm again."
                )
            } else {
                AppResult.Success(report)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            AppResult.Error(
                "Unable to delete the folder contents. Storage access may have been revoked: ${e.localizedMessage ?: "Unknown storage error."}",
                e
            )
        }
    }

    private fun deleteDocumentBlocking(documentUri: Uri): Boolean {
        if (documentUri.scheme == "file") {
            return try {
                val path = documentUri.path ?: return false
                val file = java.io.File(path)
                !file.exists() || file.delete()
            } catch (_: Exception) {
                false
            }
        }
        val contractDeleted = try {
            DocumentsContract.deleteDocument(context.contentResolver, documentUri)
        } catch (_: Exception) {
            false
        }
        if (contractDeleted) return true

        return try {
            DocumentFile.fromSingleUri(context, documentUri)?.delete() ?: false
        } catch (_: Exception) {
            false
        }
    }

    private fun collectFolderDeletionTree(folderUri: Uri): List<DocumentDeletionEntry> {
        val root = DocumentFile.fromTreeUri(context, folderUri)
            ?: DocumentFile.fromSingleUri(context, folderUri)
            ?: throw IOException("The selected folder is inaccessible.")
        if (!root.exists() || !root.isDirectory || !root.canRead() || !root.canWrite()) {
            throw IOException("The selected folder cannot be read or deleted.")
        }

        val entries = mutableListOf<DocumentDeletionEntry>()
        val pending = ArrayDeque<Pair<DocumentFile, String?>>()
        val seenUris = mutableSetOf<String>()
        pending.addLast(root to null)

        while (pending.isNotEmpty()) {
            val (document, parentUri) = pending.removeLast()
            val uri = document.uri.toString()
            if (!seenUris.add(uri)) {
                throw IOException("The document provider returned a repeated folder entry.")
            }
            if (!document.exists()) {
                throw IOException("A folder item is no longer available.")
            }
            val isDirectory = document.isDirectory
            if (isDirectory && !document.canRead()) {
                throw IOException("A nested folder cannot be read.")
            }
            if (!document.canWrite()) {
                throw IOException("A folder item cannot be deleted with the current storage permission.")
            }

            entries += DocumentDeletionEntry(
                node = SafDeletionNode(
                    uri = uri,
                    parentUri = parentUri,
                    isDirectory = isDirectory,
                    isReadable = !isDirectory || document.canRead(),
                    canDelete = document.canWrite()
                ),
                document = document
            )
            if (isDirectory) {
                val children = document.listFiles()
                children.reversed().forEach { child ->
                    pending.addLast(child to uri)
                }
            }
        }
        validateSafDeletionTree(entries.map { it.node })?.let { throw IOException(it) }
        return entries
    }

    private data class DocumentDeletionEntry(
        val node: SafDeletionNode,
        val document: DocumentFile
    )
}

data class SavedDocumentResult(
    val documentUri: Uri,
    val documentId: String,
    val storedName: String,
    val sizeBytes: Long
)

data class SafDirectoryEntry(
    val name: String,
    val uri: Uri,
    val documentId: String,
    val isDirectory: Boolean,
    val sizeBytes: Long
)

