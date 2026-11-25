package com.example.intelligentfileorganizer.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "organization_activity",
    indices = [
        Index(value = ["sourceKey"], unique = true),
        Index(value = ["updatedAt"]),
        Index(value = ["reviewStatus"])
    ]
)
data class OrganizationActivityEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val sourceKey: String,
    val sourceUri: String,
    val fileName: String,
    val mimeType: String,
    val status: String,
    val destinationFileId: Long? = null,
    val destinationFolderId: Long? = null,
    val destinationFolderPath: String? = null,
    val createdFolder: Boolean = false,
    val detail: String? = null,
    val reviewStatus: String = "PENDING",
    val wasMoved: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long
)
