package com.example.intelligentfileorganizer.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(
    tableName = "document_topic_members",
    primaryKeys = ["fileId", "topicId"],
    foreignKeys = [
        ForeignKey(
            entity = DocumentTextEntity::class,
            parentColumns = ["fileId"],
            childColumns = ["fileId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = DocumentTopicEntity::class,
            parentColumns = ["id"],
            childColumns = ["topicId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["topicId"])
    ]
)
data class DocumentTopicMemberEntity(
    val fileId: Long,
    val topicId: Long,
    val score: Float
)
