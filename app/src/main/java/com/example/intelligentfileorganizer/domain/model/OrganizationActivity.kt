package com.example.intelligentfileorganizer.domain.model

data class OrganizationActivity(
    val id: Long,
    val sourceKey: String,
    val fileName: String,
    val status: OrganizationActivityStatus,
    val destinationFileId: Long?,
    val destinationFolderId: Long?,
    val destinationFolderPath: String?,
    val createdFolder: Boolean,
    val detail: String?,
    val reviewStatus: ReviewStatus = ReviewStatus.PENDING,
    val wasMoved: Boolean = false,
    val createdAt: Long = 0L,
    val updatedAt: Long
)

enum class OrganizationActivityStatus {
    PROCESSING,
    ORGANIZED,
    NEEDS_ATTENTION
}

enum class ReviewStatus {
    PENDING,
    CONFIRMED
}
