package com.example.intelligentfileorganizer.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Upsert
import com.example.intelligentfileorganizer.data.local.entity.DocumentClassificationEntity
import com.example.intelligentfileorganizer.data.local.entity.DocumentClassificationLabelEntity
import com.example.intelligentfileorganizer.data.local.entity.DocumentEmbeddingEntity
import com.example.intelligentfileorganizer.data.local.entity.DocumentKeywordEntity
import com.example.intelligentfileorganizer.data.local.entity.DocumentTextEntity
import com.example.intelligentfileorganizer.data.local.entity.DocumentTopicEntity
import com.example.intelligentfileorganizer.data.local.entity.DocumentTopicMemberEntity
import com.example.intelligentfileorganizer.data.local.entity.RecommendationFeedbackEntity

@Dao
interface AnalysisDao {

    @Upsert
    suspend fun upsertDocumentText(entity: DocumentTextEntity)

    @Query("SELECT * FROM document_text WHERE fileId = :fileId LIMIT 1")
    suspend fun getDocumentText(fileId: Long): DocumentTextEntity?

    @Query("SELECT fileId FROM document_text")
    suspend fun getAllDocumentTextFileIds(): List<Long>

    @Query("SELECT COUNT(*) FROM document_text")
    suspend fun countDocumentText(): Int

    @Query("DELETE FROM document_text")
    suspend fun deleteAllDocumentText()

    @Query("DELETE FROM document_text WHERE fileId IN (:fileIds)")
    suspend fun deleteDocumentTextByFileIds(fileIds: List<Long>)

    @Upsert
    suspend fun upsertClassification(entity: DocumentClassificationEntity)

    @Query("SELECT * FROM document_classification WHERE fileId = :fileId LIMIT 1")
    suspend fun getClassification(fileId: Long): DocumentClassificationEntity?

    @Query("SELECT * FROM document_classification")
    suspend fun getAllClassifications(): List<DocumentClassificationEntity>

    @Query("SELECT COUNT(*) FROM document_classification")
    suspend fun countClassifications(): Int

    @Query("DELETE FROM document_classification_labels WHERE fileId = :fileId")
    suspend fun deleteClassificationLabelsForFile(fileId: Long)

    @Insert
    suspend fun insertClassificationLabels(entities: List<DocumentClassificationLabelEntity>)

    @Query("SELECT * FROM document_classification_labels WHERE fileId = :fileId ORDER BY isPrimary DESC, confidence DESC")
    suspend fun getClassificationLabels(fileId: Long): List<DocumentClassificationLabelEntity>

    @Query("SELECT * FROM document_classification_labels")
    suspend fun getAllClassificationLabels(): List<DocumentClassificationLabelEntity>

    @Query("DELETE FROM document_keywords WHERE fileId = :fileId")
    suspend fun deleteKeywordsForFile(fileId: Long)

    @Query("DELETE FROM document_classification WHERE fileId = :fileId")
    suspend fun deleteClassificationForFile(fileId: Long)

    @Insert
    suspend fun insertKeywords(entities: List<DocumentKeywordEntity>)

    @Query("SELECT * FROM document_keywords WHERE fileId = :fileId ORDER BY weight DESC, keyword COLLATE NOCASE ASC")
    suspend fun getKeywords(fileId: Long): List<DocumentKeywordEntity>

    @Query("SELECT * FROM document_keywords ORDER BY fileId")
    suspend fun getAllKeywords(): List<DocumentKeywordEntity>

    @Query("SELECT COUNT(*) FROM document_keywords")
    suspend fun countKeywords(): Int

    @Insert
    suspend fun insertTopic(entity: DocumentTopicEntity): Long

    @Query("SELECT * FROM document_topics ORDER BY displayName COLLATE NOCASE ASC")
    suspend fun getTopics(): List<DocumentTopicEntity>

    @Query("SELECT COUNT(*) FROM document_topics")
    suspend fun countTopics(): Int

    @Query("DELETE FROM document_topics")
    suspend fun deleteAllTopics()

    @Query(
        "DELETE FROM document_topics WHERE id NOT IN (" +
            "SELECT topicId FROM document_topic_members GROUP BY topicId HAVING COUNT(*) >= 2)"
    )
    suspend fun deleteTopicsWithFewerThanTwoMembers()

    @Query("DELETE FROM document_topic_members WHERE fileId = :fileId")
    suspend fun deleteTopicMembersForFile(fileId: Long)

    @Upsert
    suspend fun upsertTopicMember(entity: DocumentTopicMemberEntity)

    @Query("SELECT * FROM document_topic_members WHERE fileId = :fileId")
    suspend fun getTopicMembers(fileId: Long): List<DocumentTopicMemberEntity>

    @Query("SELECT * FROM document_topic_members")
    suspend fun getAllTopicMembers(): List<DocumentTopicMemberEntity>

    @Query("SELECT COUNT(*) FROM document_topic_members")
    suspend fun countTopicMembers(): Int

    @Upsert
    suspend fun upsertEmbedding(entity: DocumentEmbeddingEntity)

    @Query("DELETE FROM document_embeddings WHERE fileId = :fileId")
    suspend fun deleteEmbeddingForFile(fileId: Long)

    @Query("SELECT * FROM document_embeddings WHERE fileId = :fileId LIMIT 1")
    suspend fun getEmbedding(fileId: Long): DocumentEmbeddingEntity?

    @Query("SELECT COUNT(*) FROM document_embeddings")
    suspend fun countEmbeddings(): Int

    @Insert
    suspend fun insertRecommendationFeedback(entity: RecommendationFeedbackEntity): Long

    @Query("SELECT * FROM recommendation_feedback WHERE fileId = :fileId ORDER BY createdAt ASC")
    suspend fun getRecommendationFeedback(fileId: Long): List<RecommendationFeedbackEntity>

    @Query("SELECT * FROM recommendation_feedback")
    suspend fun getAllRecommendationFeedback(): List<RecommendationFeedbackEntity>

    @Query("SELECT COUNT(*) FROM recommendation_feedback")
    suspend fun countRecommendationFeedback(): Int

    @Query("SELECT DISTINCT folderId FROM recommendation_feedback")
    suspend fun getRecommendationFeedbackFolderIds(): List<Long>

    @Query("DELETE FROM recommendation_feedback WHERE folderId IN (:folderIds)")
    suspend fun deleteRecommendationFeedbackForFolderIds(folderIds: List<Long>)
}
