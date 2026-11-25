package com.example.intelligentfileorganizer.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey

@Entity(
    tableName = "document_classification",
    foreignKeys = [
        ForeignKey(
            entity = DocumentTextEntity::class,
            parentColumns = ["fileId"],
            childColumns = ["fileId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class DocumentClassificationEntity(
    @PrimaryKey
    val fileId: Long,
    val label: String,
    val confidence: Float,
    val status: String,
    val method: String,
    val classifiedAt: Long
)
