package com.example.intelligentfileorganizer.domain.analysis

import com.example.intelligentfileorganizer.domain.model.FileItem
import com.example.intelligentfileorganizer.domain.model.FolderItem

data class TopicDocumentSummary(
    val fileId: Long,
    val storedName: String,
    val folderPath: String
)

data class DiscoveredTopicView(
    val id: Long,
    val displayName: String,
    val summaryWords: String,
    val documents: List<TopicDocumentSummary>
)

data class DocumentIntelligenceSnapshot(
    val file: FileItem,
    val extractionStatus: String?,
    val extractedCharacterCount: Int,
    val classification: StoredClassification?,
    val classificationLabels: List<StoredClassificationLabel>,
    val keywords: List<StoredKeyword>,
    val topics: List<DiscoveredTopicView>,
    val recommendations: FolderRecommendationResult?,
    val folders: List<FolderItem>,
    val isAnalyzed: Boolean
)
