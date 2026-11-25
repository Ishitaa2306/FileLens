package com.example.intelligentfileorganizer.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "document_topics")
data class DocumentTopicEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val displayName: String,
    val summaryWords: String,
    val updatedAt: Long
)
