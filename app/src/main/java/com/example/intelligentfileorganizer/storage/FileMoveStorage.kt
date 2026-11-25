package com.example.intelligentfileorganizer.storage

import android.net.Uri
import com.example.intelligentfileorganizer.util.AppResult

interface FileMoveStorage {
    suspend fun saveFileToFolder(
        sourceUri: Uri,
        destinationFolderUri: Uri,
        desiredFileName: String,
        mimeType: String
    ): AppResult<SavedDocumentResult>

    suspend fun deleteDocument(documentUri: Uri): Boolean
}
