package com.example.intelligentfileorganizer.data.repository

import androidx.room.withTransaction
import com.example.intelligentfileorganizer.data.local.AnalysisDatabase
import com.example.intelligentfileorganizer.data.local.dao.AnalysisDao
import com.example.intelligentfileorganizer.data.local.entity.DocumentClassificationEntity
import com.example.intelligentfileorganizer.data.local.entity.DocumentClassificationLabelEntity
import com.example.intelligentfileorganizer.data.local.entity.DocumentEmbeddingEntity
import com.example.intelligentfileorganizer.data.local.entity.DocumentKeywordEntity
import com.example.intelligentfileorganizer.data.local.entity.DocumentTextEntity
import com.example.intelligentfileorganizer.data.local.entity.DocumentTopicEntity
import com.example.intelligentfileorganizer.data.local.entity.DocumentTopicMemberEntity
import com.example.intelligentfileorganizer.data.local.entity.RecommendationFeedbackEntity
import com.example.intelligentfileorganizer.domain.analysis.AnalysisRepository
import com.example.intelligentfileorganizer.domain.analysis.AnalysisTableCounts
import com.example.intelligentfileorganizer.domain.analysis.StoredClassification
import com.example.intelligentfileorganizer.domain.analysis.StoredClassificationLabel
import com.example.intelligentfileorganizer.domain.analysis.StoredDocumentText
import com.example.intelligentfileorganizer.domain.analysis.StoredEmbedding
import com.example.intelligentfileorganizer.domain.analysis.StoredKeyword
import com.example.intelligentfileorganizer.domain.analysis.StoredRecommendationFeedback
import com.example.intelligentfileorganizer.domain.analysis.StoredTopic
import com.example.intelligentfileorganizer.domain.analysis.StoredTopicMember
import com.example.intelligentfileorganizer.domain.analysis.TopicClusterDraft

class RoomAnalysisRepository(
    private val database: AnalysisDatabase
) : AnalysisRepository {

    private val dao: AnalysisDao
        get() = database.analysisDao()

    override suspend fun saveDocumentAnalysis(
        text: StoredDocumentText,
        classification: StoredClassification,
        labels: List<StoredClassificationLabel>,
        keywords: List<StoredKeyword>
    ) {
        require(classification.fileId == text.fileId)
        require(labels.all { it.fileId == text.fileId })
        require(keywords.all { it.fileId == text.fileId })
        require(labels.count { it.isPrimary } <= 1)

        val normalizedLabels = (labels.ifEmpty {
            listOf(
                StoredClassificationLabel(
                    fileId = text.fileId,
                    label = classification.label,
                    confidence = classification.confidence,
                    isPrimary = true
                )
            )
        }).distinctBy { it.label.trim().lowercase() }
        val keywordEntities = keywords.distinctBy { it.keyword.trim().lowercase() }
            .map { it.toEntity() }

        database.withTransaction {
            dao.upsertDocumentText(text.toEntity())
            dao.deleteClassificationForFile(text.fileId)
            dao.deleteClassificationLabelsForFile(text.fileId)
            dao.deleteKeywordsForFile(text.fileId)
            dao.deleteTopicMembersForFile(text.fileId)
            dao.deleteEmbeddingForFile(text.fileId)
            dao.deleteTopicsWithFewerThanTwoMembers()
            dao.upsertClassification(classification.toEntity())
            dao.insertClassificationLabels(normalizedLabels.map { it.toEntity() })
            if (keywordEntities.isNotEmpty()) dao.insertKeywords(keywordEntities)
        }
    }

    override suspend fun replaceDocumentText(record: StoredDocumentText) {
        database.withTransaction {
            dao.upsertDocumentText(record.toEntity())
            dao.deleteClassificationForFile(record.fileId)
            dao.deleteClassificationLabelsForFile(record.fileId)
            dao.deleteKeywordsForFile(record.fileId)
            dao.deleteTopicMembersForFile(record.fileId)
            dao.deleteEmbeddingForFile(record.fileId)
            dao.deleteTopicsWithFewerThanTwoMembers()
        }
    }

    override suspend fun getDocumentText(fileId: Long): StoredDocumentText? {
        return dao.getDocumentText(fileId)?.toStored()
    }

    override suspend fun replaceClassification(
        record: StoredClassification,
        labels: List<StoredClassificationLabel>
    ) {
        require(labels.all { it.fileId == record.fileId })
        require(labels.count { it.isPrimary } <= 1)
        val normalizedLabels = (labels.ifEmpty {
            listOf(
                StoredClassificationLabel(
                    fileId = record.fileId,
                    label = record.label,
                    confidence = record.confidence,
                    isPrimary = true
                )
            )
        }).distinctBy { it.label.trim().lowercase() }
        database.withTransaction {
            dao.upsertClassification(record.toEntity())
            dao.deleteClassificationLabelsForFile(record.fileId)
            dao.insertClassificationLabels(normalizedLabels.map { it.toEntity() })
        }
    }

    override suspend fun getClassification(fileId: Long): StoredClassification? {
        return dao.getClassification(fileId)?.toStored()
    }

    override suspend fun getClassificationLabels(fileId: Long): List<StoredClassificationLabel> {
        return dao.getClassificationLabels(fileId).map { it.toStored() }
    }

    override suspend fun getAllClassificationLabels(): List<StoredClassificationLabel> {
        return dao.getAllClassificationLabels().map { it.toStored() }
    }

    override suspend fun replaceKeywords(fileId: Long, keywords: List<StoredKeyword>) {
        require(keywords.all { it.fileId == fileId }) {
            "All replacement keywords must belong to fileId $fileId."
        }
        val entities = keywords
            .distinctBy { it.keyword }
            .map { it.toEntity() }
        database.withTransaction {
            dao.deleteKeywordsForFile(fileId)
            if (entities.isNotEmpty()) {
                dao.insertKeywords(entities)
            }
        }
    }

    override suspend fun getKeywords(fileId: Long): List<StoredKeyword> {
        return dao.getKeywords(fileId).map { it.toStored() }
    }

    override suspend fun getAllKeywords(): List<StoredKeyword> {
        return dao.getAllKeywords().map { it.toStored() }
    }

    override suspend fun insertTopic(topic: StoredTopic): Long {
        return dao.insertTopic(topic.toEntity())
    }

    override suspend fun getTopics(): List<StoredTopic> {
        return dao.getTopics().map { it.toStored() }
    }

    override suspend fun addTopicMember(member: StoredTopicMember) {
        dao.upsertTopicMember(member.toEntity())
    }

    override suspend fun getTopicMembers(fileId: Long): List<StoredTopicMember> {
        return dao.getTopicMembers(fileId).map { it.toStored() }
    }

    override suspend fun getAllTopicMembers(): List<StoredTopicMember> {
        return dao.getAllTopicMembers().map { it.toStored() }
    }

    override suspend fun replaceAllTopicClusters(clusters: List<TopicClusterDraft>) {
        require(clusters.all { it.members.size >= 2 })
        require(clusters.map { it.displayName.trim().lowercase() }.distinct().size == clusters.size)
        database.withTransaction {
            dao.deleteAllTopics()
            clusters.forEach { cluster ->
                val topicId = dao.insertTopic(
                    DocumentTopicEntity(
                        displayName = cluster.displayName,
                        summaryWords = cluster.summaryWords,
                        updatedAt = System.currentTimeMillis()
                    )
                )
                cluster.members.distinctBy { it.fileId }.forEach { member ->
                    dao.upsertTopicMember(
                        DocumentTopicMemberEntity(
                            fileId = member.fileId,
                            topicId = topicId,
                            score = member.score
                        )
                    )
                }
            }
        }
    }

    override suspend fun replaceEmbedding(record: StoredEmbedding) {
        dao.upsertEmbedding(record.toEntity())
    }

    override suspend fun getEmbedding(fileId: Long): StoredEmbedding? {
        return dao.getEmbedding(fileId)?.toStored()
    }

    override suspend fun addRecommendationFeedback(record: StoredRecommendationFeedback): Long {
        return dao.insertRecommendationFeedback(record.toEntity())
    }

    override suspend fun getRecommendationFeedback(fileId: Long): List<StoredRecommendationFeedback> {
        return dao.getRecommendationFeedback(fileId).map { it.toStored() }
    }

    override suspend fun getAllRecommendationFeedback(): List<StoredRecommendationFeedback> {
        return dao.getAllRecommendationFeedback().map { it.toStored() }
    }

    override suspend fun analysisTableCounts(): AnalysisTableCounts {
        return AnalysisTableCounts(
            documentText = dao.countDocumentText(),
            classifications = dao.countClassifications(),
            keywords = dao.countKeywords(),
            topics = dao.countTopics(),
            topicMembers = dao.countTopicMembers(),
            embeddings = dao.countEmbeddings(),
            recommendationFeedback = dao.countRecommendationFeedback()
        )
    }

    override suspend fun deleteAllAnalysisData() {
        database.withTransaction {
            dao.deleteAllDocumentText()
            dao.deleteAllTopics()
        }
    }

    override suspend fun deleteAnalysisForFile(fileId: Long) {
        deleteAnalysisForFiles(listOf(fileId))
    }

    override suspend fun deleteAnalysisForFiles(fileIds: Collection<Long>) {
        val ids = fileIds.distinct()
        if (ids.isEmpty()) return
        database.withTransaction {
            ids.chunked(SQL_VARIABLE_CHUNK).forEach { chunk ->
                dao.deleteDocumentTextByFileIds(chunk)
            }
            dao.deleteTopicsWithFewerThanTwoMembers()
        }
    }

    override suspend fun deleteOrphanedAnalysis(existingFileIds: Set<Long>) {
        if (existingFileIds.isEmpty()) {
            deleteAllAnalysisData()
            return
        }
        database.withTransaction {
            val orphans = dao.getAllDocumentTextFileIds().filter { it !in existingFileIds }
            orphans.chunked(SQL_VARIABLE_CHUNK).forEach { chunk ->
                dao.deleteDocumentTextByFileIds(chunk)
            }
            dao.deleteTopicsWithFewerThanTwoMembers()
        }
    }

    override suspend fun deleteRecommendationFeedbackForMissingFolders(
        existingFolderIds: Set<Long>
    ) {
        database.withTransaction {
            val orphanedFolderIds = dao.getRecommendationFeedbackFolderIds()
                .filter { it !in existingFolderIds }
            orphanedFolderIds.chunked(SQL_VARIABLE_CHUNK).forEach { chunk ->
                dao.deleteRecommendationFeedbackForFolderIds(chunk)
            }
        }
    }

    private companion object {
        const val SQL_VARIABLE_CHUNK = 500
    }
}

private fun StoredDocumentText.toEntity(): DocumentTextEntity {
    return DocumentTextEntity(
        fileId = fileId,
        extractedText = extractedText,
        status = status,
        source = source,
        characterCount = characterCount,
        truncated = truncated,
        truncatedByPageLimit = truncatedByPageLimit,
        truncatedByCharacterLimit = truncatedByCharacterLimit,
        analyzedAt = analyzedAt
    )
}

private fun DocumentTextEntity.toStored(): StoredDocumentText {
    return StoredDocumentText(
        fileId = fileId,
        extractedText = extractedText,
        status = status,
        source = source,
        characterCount = characterCount,
        truncated = truncated,
        truncatedByPageLimit = truncatedByPageLimit,
        truncatedByCharacterLimit = truncatedByCharacterLimit,
        analyzedAt = analyzedAt
    )
}

private fun StoredClassification.toEntity(): DocumentClassificationEntity {
    return DocumentClassificationEntity(
        fileId = fileId,
        label = label,
        confidence = confidence,
        status = status,
        method = method,
        classifiedAt = classifiedAt
    )
}

private fun DocumentClassificationEntity.toStored(): StoredClassification {
    return StoredClassification(
        fileId = fileId,
        label = label,
        confidence = confidence,
        status = status,
        method = method,
        classifiedAt = classifiedAt
    )
}

private fun StoredClassificationLabel.toEntity(): DocumentClassificationLabelEntity {
    return DocumentClassificationLabelEntity(
        fileId = fileId,
        label = label,
        confidence = confidence,
        isPrimary = isPrimary
    )
}

private fun DocumentClassificationLabelEntity.toStored(): StoredClassificationLabel {
    return StoredClassificationLabel(
        fileId = fileId,
        label = label,
        confidence = confidence,
        isPrimary = isPrimary
    )
}

private fun StoredKeyword.toEntity(): DocumentKeywordEntity {
    return DocumentKeywordEntity(
        fileId = fileId,
        keyword = keyword,
        weight = weight
    )
}

private fun DocumentKeywordEntity.toStored(): StoredKeyword {
    return StoredKeyword(
        fileId = fileId,
        keyword = keyword,
        weight = weight
    )
}

private fun StoredTopic.toEntity(): DocumentTopicEntity {
    return DocumentTopicEntity(
        id = id,
        displayName = displayName,
        summaryWords = summaryWords,
        updatedAt = updatedAt
    )
}

private fun DocumentTopicEntity.toStored(): StoredTopic {
    return StoredTopic(
        id = id,
        displayName = displayName,
        summaryWords = summaryWords,
        updatedAt = updatedAt
    )
}

private fun StoredTopicMember.toEntity(): DocumentTopicMemberEntity {
    return DocumentTopicMemberEntity(
        fileId = fileId,
        topicId = topicId,
        score = score
    )
}

private fun DocumentTopicMemberEntity.toStored(): StoredTopicMember {
    return StoredTopicMember(
        fileId = fileId,
        topicId = topicId,
        score = score
    )
}

private fun StoredEmbedding.toEntity(): DocumentEmbeddingEntity {
    return DocumentEmbeddingEntity(
        fileId = fileId,
        modelVersion = modelVersion,
        vector = vector,
        dimension = dimension,
        createdAt = createdAt
    )
}

private fun DocumentEmbeddingEntity.toStored(): StoredEmbedding {
    return StoredEmbedding(
        fileId = fileId,
        modelVersion = modelVersion,
        vector = vector,
        dimension = dimension,
        createdAt = createdAt
    )
}

private fun StoredRecommendationFeedback.toEntity(): RecommendationFeedbackEntity {
    return RecommendationFeedbackEntity(
        id = id,
        fileId = fileId,
        folderId = folderId,
        accepted = accepted,
        createdAt = createdAt
    )
}

private fun RecommendationFeedbackEntity.toStored(): StoredRecommendationFeedback {
    return StoredRecommendationFeedback(
        id = id,
        fileId = fileId,
        folderId = folderId,
        accepted = accepted,
        createdAt = createdAt
    )
}
