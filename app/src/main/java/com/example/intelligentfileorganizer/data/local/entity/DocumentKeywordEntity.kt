package com.example.intelligentfileorganizer.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "document_keywords",
    foreignKeys = [
        ForeignKey(
            entity = DocumentTextEntity::class,
            parentColumns = ["fileId"],
            childColumns = ["fileId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["fileId", "keyword"], unique = true)
    ]
)
data class DocumentKeywordEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val fileId: Long,
    val keyword: String,
    val weight: Float
)
