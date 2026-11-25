package com.example.intelligentfileorganizer.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "document_text")
data class DocumentTextEntity(
    @PrimaryKey
    val fileId: Long,
    val extractedText: String?,
    val status: String,
    val source: String,
    val characterCount: Int,
    val truncated: Boolean,
    val truncatedByPageLimit: Boolean,
    val truncatedByCharacterLimit: Boolean,
    val analyzedAt: Long
)
