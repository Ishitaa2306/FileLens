package com.example.intelligentfileorganizer.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(
    tableName = "document_classification_labels",
    primaryKeys = ["fileId", "label"],
    foreignKeys = [
        ForeignKey(
            entity = DocumentTextEntity::class,
            parentColumns = ["fileId"],
            childColumns = ["fileId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["fileId"])]
)
data class DocumentClassificationLabelEntity(
    val fileId: Long,
    val label: String,
    val confidence: Float,
    val isPrimary: Boolean
)
