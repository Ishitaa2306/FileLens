package com.example.intelligentfileorganizer.domain.model

data class FileItem(
    val id: Long = 0,
    val originalName: String,
    val storedName: String,
    val mimeType: String,
    val extension: String,
    val sizeBytes: Long,
    val documentUri: String,
    val documentId: String,
    val folderId: Long,
    val folderPath: String = "",
    val importedAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val sourceKey: String? = null,
    val retentionDuration: String? = null,
    val expiryTimestamp: Long? = null,
    val retentionStatus: String = "ACTIVE",
    val reminderStatus: String = "NONE",
    val lastReminderTimestamp: Long? = null,
    val isInRecycleBin: Boolean = false,
    val recycledAt: Long? = null,
    val originalFolderId: Long? = null,
    val originalFolderPath: String? = null,
    val originalSourceUri: String? = null
)
