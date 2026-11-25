package com.example.intelligentfileorganizer.domain.analysis

interface AnalysisRepository {
    suspend fun saveDocumentAnalysis(
        text: StoredDocumentText,
        classification: StoredClassification,
        labels: List<StoredClassificationLabel>,
        keywords: List<StoredKeyword>
    )

    suspend fun replaceDocumentText(record: StoredDocumentText)

    suspend fun getDocumentText(fileId: Long): StoredDocumentText?

    suspend fun replaceClassification(
        record: StoredClassification,
        labels: List<StoredClassificationLabel> = emptyList()
    )

    suspend fun getClassification(fileId: Long): StoredClassification?

    suspend fun getClassificationLabels(fileId: Long): List<StoredClassificationLabel>

    suspend fun getAllClassificationLabels(): List<StoredClassificationLabel>

    suspend fun replaceKeywords(fileId: Long, keywords: List<StoredKeyword>)

    suspend fun getKeywords(fileId: Long): List<StoredKeyword>

    suspend fun getAllKeywords(): List<StoredKeyword>

    suspend fun insertTopic(topic: StoredTopic): Long

    suspend fun getTopics(): List<StoredTopic>

    suspend fun addTopicMember(member: StoredTopicMember)

    suspend fun getTopicMembers(fileId: Long): List<StoredTopicMember>

    suspend fun getAllTopicMembers(): List<StoredTopicMember>

    suspend fun replaceAllTopicClusters(clusters: List<TopicClusterDraft>)

    suspend fun replaceEmbedding(record: StoredEmbedding)

    suspend fun getEmbedding(fileId: Long): StoredEmbedding?

    suspend fun addRecommendationFeedback(record: StoredRecommendationFeedback): Long

    suspend fun getRecommendationFeedback(fileId: Long): List<StoredRecommendationFeedback>

    suspend fun getAllRecommendationFeedback(): List<StoredRecommendationFeedback>

    suspend fun analysisTableCounts(): AnalysisTableCounts

    suspend fun deleteAllAnalysisData()

    suspend fun deleteAnalysisForFile(fileId: Long)

    suspend fun deleteAnalysisForFiles(fileIds: Collection<Long>)

    suspend fun deleteOrphanedAnalysis(existingFileIds: Set<Long>)

    suspend fun deleteRecommendationFeedbackForMissingFolders(existingFolderIds: Set<Long>)
}
