package com.example.intelligentfileorganizer.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey

@Entity(
    tableName = "document_embeddings",
    foreignKeys = [
        ForeignKey(
            entity = DocumentTextEntity::class,
            parentColumns = ["fileId"],
            childColumns = ["fileId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class DocumentEmbeddingEntity(
    @PrimaryKey
    val fileId: Long,
    val modelVersion: String,
    val vector: ByteArray,
    val dimension: Int,
    val createdAt: Long
)
