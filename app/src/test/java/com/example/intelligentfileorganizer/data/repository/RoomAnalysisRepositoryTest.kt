package com.example.intelligentfileorganizer.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.intelligentfileorganizer.data.local.AnalysisDatabase
import com.example.intelligentfileorganizer.data.local.entity.DocumentClassificationEntity
import com.example.intelligentfileorganizer.data.local.entity.DocumentEmbeddingEntity
import com.example.intelligentfileorganizer.data.local.entity.DocumentKeywordEntity
import com.example.intelligentfileorganizer.data.local.entity.DocumentTextEntity
import com.example.intelligentfileorganizer.domain.analysis.StoredClassification
import com.example.intelligentfileorganizer.domain.analysis.StoredClassificationLabel
import com.example.intelligentfileorganizer.domain.analysis.StoredDocumentText
import com.example.intelligentfileorganizer.domain.analysis.StoredEmbedding
import com.example.intelligentfileorganizer.domain.analysis.StoredKeyword
import com.example.intelligentfileorganizer.domain.analysis.StoredRecommendationFeedback
import com.example.intelligentfileorganizer.domain.analysis.StoredTopic
import com.example.intelligentfileorganizer.domain.analysis.StoredTopicMember
import com.example.intelligentfileorganizer.domain.analysis.TopicClusterDraft
import com.example.intelligentfileorganizer.domain.analysis.TopicMemberDraft
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RoomAnalysisRepositoryTest {

    private lateinit var database: AnalysisDatabase
    private lateinit var repository: RoomAnalysisRepository

    @Before
    fun createDatabase() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, AnalysisDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = RoomAnalysisRepository(database)
    }

    @After
    fun closeDatabase() {
        database.close()
    }

    @Test
    fun databaseCreatesAllTablesAndStartsEmpty() = runBlocking {
        assertEquals(
            com.example.intelligentfileorganizer.domain.analysis.AnalysisTableCounts(
                documentText = 0,
                classifications = 0,
                keywords = 0,
                topics = 0,
                topicMembers = 0,
                embeddings = 0,
                recommendationFeedback = 0
            ),
            repository.analysisTableCounts()
        )
    }

    @Test
    fun repositoryUpsertsTextClassificationAndKeywords() = runBlocking {
        repository.replaceDocumentText(textRecord(fileId = 7, text = "first extraction"))
        repository.replaceClassification(classification(fileId = 7, label = "old"))
        repository.replaceClassification(classification(fileId = 7, label = "updated"))
        repository.replaceKeywords(
            fileId = 7,
            keywords = listOf(
                StoredKeyword(fileId = 7, keyword = "second", weight = 0.4f),
                StoredKeyword(fileId = 7, keyword = "first", weight = 0.9f),
                StoredKeyword(fileId = 7, keyword = "first", weight = 0.5f)
            )
        )

        assertEquals("first extraction", repository.getDocumentText(7)?.extractedText)
        assertEquals("updated", repository.getClassification(7)?.label)
        assertEquals(listOf("first", "second"), repository.getKeywords(7).map { it.keyword })
        assertEquals(2, repository.getKeywords(7).size)
    }

    @Test
    fun classificationStoresMultipleSubjectsAndReprocessingInvalidatesThem() = runBlocking {
        repository.replaceDocumentText(textRecord(fileId = 8, text = "machine learning"))
        repository.replaceClassification(
            classification(fileId = 8, label = "Machine Learning"),
            labels = listOf(
                StoredClassificationLabel(8, "Machine Learning", 0.88f, true),
                StoredClassificationLabel(8, "Artificial Intelligence", 0.61f, false)
            )
        )

        assertEquals(
            listOf("Machine Learning", "Artificial Intelligence"),
            repository.getClassificationLabels(8).map { it.label }
        )

        repository.replaceDocumentText(textRecord(fileId = 8, text = "reprocessed text"))

        assertEquals(emptyList<StoredClassificationLabel>(), repository.getClassificationLabels(8))
    }

    @Test
    fun replacingKeywordsRejectsMismatchedDocumentIdsWithoutDeletingCurrentKeywords() = runBlocking {
        repository.replaceDocumentText(textRecord(fileId = 9, text = "document"))
        repository.replaceKeywords(9, listOf(StoredKeyword(9, "retained", 1f)))

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                repository.replaceKeywords(9, listOf(StoredKeyword(10, "wrong", 1f)))
            }
        }

        assertEquals(listOf("retained"), repository.getKeywords(9).map { it.keyword })
    }

    @Test
    fun replacingTextInvalidatesDerivedAnalysisButPreservesFeedbackHistory() = runBlocking {
        repository.replaceDocumentText(textRecord(fileId = 11, text = "old text"))
        repository.replaceClassification(classification(fileId = 11, label = "old"))
        repository.replaceKeywords(11, listOf(StoredKeyword(11, "old", 1f)))
        val topicId = repository.insertTopic(
            StoredTopic(displayName = "Topic", summaryWords = "summary", updatedAt = 1L)
        )
        repository.addTopicMember(StoredTopicMember(fileId = 11, topicId = topicId, score = 0.5f))
        repository.replaceEmbedding(
            StoredEmbedding(fileId = 11, modelVersion = "v1", vector = byteArrayOf(1), dimension = 1, createdAt = 1L)
        )
        repository.addRecommendationFeedback(
            StoredRecommendationFeedback(fileId = 11, folderId = 3, accepted = true, createdAt = 1L)
        )

        repository.replaceDocumentText(textRecord(fileId = 11, text = "new text"))

        assertEquals("new text", repository.getDocumentText(11)?.extractedText)
        assertNull(repository.getClassification(11))
        assertEquals(emptyList<StoredKeyword>(), repository.getKeywords(11))
        assertEquals(emptyList<StoredTopicMember>(), repository.getTopicMembers(11))
        assertNull(repository.getEmbedding(11))
        assertEquals(0, repository.getTopics().size)
        assertEquals(1, repository.getRecommendationFeedback(11).size)
    }

    @Test
    fun topicMemberUpsertUpdatesExistingScore() = runBlocking {
        repository.replaceDocumentText(textRecord(fileId = 13, text = "document"))
        val topicId = repository.insertTopic(
            StoredTopic(displayName = "Topic", summaryWords = "summary", updatedAt = 1L)
        )
        repository.addTopicMember(StoredTopicMember(fileId = 13, topicId = topicId, score = 0.2f))
        repository.addTopicMember(StoredTopicMember(fileId = 13, topicId = topicId, score = 0.8f))

        assertEquals(0.8f, repository.getTopicMembers(13).single().score, 0f)
    }

    @Test
    fun replacingCollectionTopicsRebuildsMembershipWithoutDuplicates() = runBlocking {
        repository.replaceDocumentText(textRecord(fileId = 14, text = "first"))
        repository.replaceDocumentText(textRecord(fileId = 15, text = "second"))
        val cluster = TopicClusterDraft(
            displayName = "Machine Learning",
            summaryWords = "machine learning, neural network",
            members = listOf(
                TopicMemberDraft(fileId = 14, score = 0.8f),
                TopicMemberDraft(fileId = 15, score = 0.7f)
            )
        )

        repository.replaceAllTopicClusters(listOf(cluster))
        repository.replaceAllTopicClusters(listOf(cluster))

        assertEquals(1, repository.getTopics().size)
        assertEquals(2, repository.getAllTopicMembers().size)
        repository.replaceAllTopicClusters(emptyList())
        assertEquals(0, repository.getTopics().size)
        assertEquals(0, repository.getAllTopicMembers().size)
    }

    @Test
    fun deletingAnalysisForDocumentCascadesToAllDependentRows() = runBlocking {
        repository.replaceDocumentText(textRecord(fileId = 19, text = "document"))
        repository.replaceClassification(classification(fileId = 19, label = "label"))
        repository.replaceKeywords(19, listOf(StoredKeyword(19, "keyword", 1f)))
        val topicId = repository.insertTopic(
            StoredTopic(displayName = "Topic", summaryWords = "summary", updatedAt = 1L)
        )
        repository.addTopicMember(StoredTopicMember(fileId = 19, topicId = topicId, score = 1f))
        repository.replaceEmbedding(
            StoredEmbedding(fileId = 19, modelVersion = "v1", vector = byteArrayOf(2), dimension = 1, createdAt = 1L)
        )
        repository.addRecommendationFeedback(
            StoredRecommendationFeedback(fileId = 19, folderId = 3, accepted = false, createdAt = 1L)
        )

        repository.deleteAnalysisForFile(19)

        assertEquals(0, repository.analysisTableCounts().documentText)
        assertEquals(0, repository.analysisTableCounts().classifications)
        assertEquals(0, repository.analysisTableCounts().keywords)
        assertEquals(0, repository.analysisTableCounts().topicMembers)
        assertEquals(0, repository.analysisTableCounts().topics)
        assertEquals(0, repository.analysisTableCounts().embeddings)
        assertEquals(0, repository.analysisTableCounts().recommendationFeedback)
        assertEquals(emptyList<StoredClassificationLabel>(), repository.getClassificationLabels(19))
    }

    @Test
    fun deletingDocumentRemovesTopicsThatNoLongerHaveMultipleMembers() = runBlocking {
        repository.replaceDocumentText(textRecord(fileId = 41, text = "first"))
        repository.replaceDocumentText(textRecord(fileId = 42, text = "second"))
        repository.replaceAllTopicClusters(
            listOf(
                TopicClusterDraft(
                    displayName = "Shared Topic",
                    summaryWords = "shared terms",
                    members = listOf(
                        TopicMemberDraft(fileId = 41, score = 0.8f),
                        TopicMemberDraft(fileId = 42, score = 0.7f)
                    )
                )
            )
        )

        repository.deleteAnalysisForFile(41)

        assertEquals(0, repository.getTopics().size)
        assertEquals(0, repository.getAllTopicMembers().size)
    }

    @Test
    fun foreignKeysRejectAnalysisWithoutDocumentTextAndCascadeOnDelete() = runBlocking {
        val dao = database.analysisDao()

        try {
            dao.upsertClassification(
                DocumentClassificationEntity(
                    fileId = 23,
                    label = "label",
                    confidence = 0.9f,
                    status = "success",
                    method = "test",
                    classifiedAt = 1L
                )
            )
            throw AssertionError("Expected the foreign-key constraint to reject the classification.")
        } catch (_: android.database.sqlite.SQLiteConstraintException) {
            Unit
        }

        dao.upsertDocumentText(
            DocumentTextEntity(
                fileId = 23,
                extractedText = "text",
                status = "success",
                source = "image",
                characterCount = 4,
                truncated = false,
                truncatedByPageLimit = false,
                truncatedByCharacterLimit = false,
                analyzedAt = 1L
            )
        )
        dao.upsertClassification(
            DocumentClassificationEntity(
                fileId = 23,
                label = "label",
                confidence = 0.9f,
                status = "success",
                method = "test",
                classifiedAt = 1L
            )
        )
        dao.insertKeywords(listOf(DocumentKeywordEntity(fileId = 23, keyword = "word", weight = 1f)))
        dao.upsertEmbedding(
            DocumentEmbeddingEntity(
                fileId = 23,
                modelVersion = "v1",
                vector = byteArrayOf(1),
                dimension = 1,
                createdAt = 1L
            )
        )

        dao.deleteDocumentTextByFileIds(listOf(23))

        assertNull(dao.getClassification(23))
        assertEquals(0, dao.getKeywords(23).size)
        assertNull(dao.getEmbedding(23))
    }

    @Test
    fun orphanCleanupRemovesMissingDocumentsAndRetainsPresentDocuments() = runBlocking {
        repository.replaceDocumentText(textRecord(fileId = 29, text = "keep"))
        repository.replaceDocumentText(textRecord(fileId = 31, text = "remove"))
        repository.replaceClassification(classification(fileId = 29, label = "keep"))
        repository.replaceClassification(classification(fileId = 31, label = "remove"))

        repository.deleteOrphanedAnalysis(setOf(29))

        assertNotNull(repository.getDocumentText(29))
        assertNotNull(repository.getClassification(29))
        assertNull(repository.getDocumentText(31))
        assertNull(repository.getClassification(31))
    }

    @Test
    fun folderCleanupRemovesFeedbackForFoldersThatNoLongerExist() = runBlocking {
        repository.replaceDocumentText(textRecord(fileId = 37, text = "document"))
        repository.addRecommendationFeedback(
            StoredRecommendationFeedback(fileId = 37, folderId = 5, accepted = true, createdAt = 1L)
        )
        repository.addRecommendationFeedback(
            StoredRecommendationFeedback(fileId = 37, folderId = 8, accepted = false, createdAt = 2L)
        )

        repository.deleteRecommendationFeedbackForMissingFolders(setOf(5))

        assertEquals(
            listOf(5L),
            repository.getRecommendationFeedback(37).map { it.folderId }
        )
    }

    private fun textRecord(fileId: Long, text: String) = StoredDocumentText(
        fileId = fileId,
        extractedText = text,
        status = "success",
        source = "image_ocr",
        characterCount = text.length,
        truncated = false,
        truncatedByPageLimit = false,
        truncatedByCharacterLimit = false,
        analyzedAt = 1L
    )

    private fun classification(fileId: Long, label: String) = StoredClassification(
        fileId = fileId,
        label = label,
        confidence = 0.9f,
        status = "success",
        method = "test",
        classifiedAt = 1L
    )
}
