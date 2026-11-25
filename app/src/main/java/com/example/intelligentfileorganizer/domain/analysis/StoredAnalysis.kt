package com.example.intelligentfileorganizer.domain.analysis

data class StoredDocumentText(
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

data class StoredClassification(
    val fileId: Long,
    val label: String,
    val confidence: Float,
    val status: String,
    val method: String,
    val classifiedAt: Long
)

data class StoredClassificationLabel(
    val fileId: Long,
    val label: String,
    val confidence: Float,
    val isPrimary: Boolean
)

data class StoredKeyword(
    val fileId: Long,
    val keyword: String,
    val weight: Float
)

data class StoredTopic(
    val id: Long = 0,
    val displayName: String,
    val summaryWords: String,
    val updatedAt: Long
)

data class StoredTopicMember(
    val fileId: Long,
    val topicId: Long,
    val score: Float
)

data class TopicMemberDraft(
    val fileId: Long,
    val score: Float
)

data class TopicClusterDraft(
    val displayName: String,
    val summaryWords: String,
    val members: List<TopicMemberDraft>
)

data class TopicDocumentProfile(
    val fileId: Long,
    val labels: Set<String>,
    val keywords: Map<String, Float>
)

data class StoredEmbedding(
    val fileId: Long,
    val modelVersion: String,
    val vector: ByteArray,
    val dimension: Int,
    val createdAt: Long
)

data class StoredRecommendationFeedback(
    val id: Long = 0,
    val fileId: Long,
    val folderId: Long,
    val accepted: Boolean,
    val createdAt: Long
)

data class AnalysisTableCounts(
    val documentText: Int,
    val classifications: Int,
    val keywords: Int,
    val topics: Int,
    val topicMembers: Int,
    val embeddings: Int,
    val recommendationFeedback: Int
)
