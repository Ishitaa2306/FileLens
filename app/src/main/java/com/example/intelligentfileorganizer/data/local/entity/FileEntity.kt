package com.example.intelligentfileorganizer.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "files",
    foreignKeys = [
        ForeignKey(
            entity = FolderEntity::class,
            parentColumns = ["id"],
            childColumns = ["folderId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["folderId"]),
        Index(value = ["documentUri"], unique = true),
        Index(value = ["sourceKey"], unique = true),
        Index(value = ["isInRecycleBin"]),
        Index(value = ["expiryTimestamp"])
    ]
)
data class FileEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val originalName: String,
    val storedName: String,
    val mimeType: String,
    val extension: String,
    val sizeBytes: Long,
    val documentUri: String,
    val documentId: String,
    val folderId: Long,
    val importedAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val sourceKey: String? = null,

    // Retention Timer fields
    val retentionDuration: String? = null,
    val expiryTimestamp: Long? = null,
    val retentionStatus: String = "ACTIVE",
    val reminderStatus: String = "NONE",
    val lastReminderTimestamp: Long? = null,

    // Recycle Bin & Source fields
    val isInRecycleBin: Boolean = false,
    val recycledAt: Long? = null,
    val originalFolderId: Long? = null,
    val originalFolderPath: String? = null,
    val originalSourceUri: String? = null
)
