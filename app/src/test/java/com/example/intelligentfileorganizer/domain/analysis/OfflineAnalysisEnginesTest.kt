package com.example.intelligentfileorganizer.domain.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineAnalysisEnginesTest {

    @Test
    fun preprocessingNormalizesUnicodeAndExtractsMeaningfulPhrases() {
        val prepared = TextPreprocessor.preprocess(
            "THE Machine-learning model uses Café data, and the model is trained."
        )

        assertTrue("machine" in prepared.tokens)
        assertTrue("cafe" in prepared.tokens)
        assertTrue("machine learning" in prepared.featureCounts)
        assertFalse("the" in prepared.tokens)
        assertFalse("and" in prepared.tokens)
    }

    @Test
    fun keywordExtractionRanksPhrasesAndUsesCorpusDocumentFrequency() {
        val prepared = TextPreprocessor.preprocess(
            "machine learning machine learning neural network training"
        )
        val keywords = KeywordExtractor.extract(
            preparedText = prepared,
            corpusDocumentCount = 10,
            documentFrequencies = mapOf("machine" to 8, "machine learning" to 1)
        )

        assertTrue(keywords.any { it.text == "machine learning" })
        assertTrue(keywords.first().weight >= keywords.last().weight)
        assertEquals(1f, keywords.maxOf { it.weight }, 0f)
    }

    @Test
    fun classifierRecognizesRepresentativeMachineLearningAndDbmsDocuments() {
        val machineLearning = DocumentClassifier.classify(
            TextPreprocessor.preprocess(
                "Machine learning models train neural networks using gradient descent and training data."
            )
        )
        val dbms = DocumentClassifier.classify(
            TextPreprocessor.preprocess(
                "A relational database management system uses SQL queries, transactions, indexes, and database normalization."
            )
        )

        assertEquals("Machine Learning", machineLearning.primaryLabel)
        assertTrue(machineLearning.labels.any { it.label == "Artificial Intelligence" })
        assertEquals("DBMS", dbms.primaryLabel)
    }

    @Test
    fun classifierUsesUnknownFallbackWhenEvidenceIsInsufficient() {
        val result = DocumentClassifier.classify(
            TextPreprocessor.preprocess("A short note with no subject-specific evidence.")
        )

        assertEquals(DocumentClassifier.UNKNOWN_LABEL, result.primaryLabel)
        assertEquals(0f, result.confidence, 0f)
        assertEquals("LOW_CONFIDENCE", result.status)
    }

    @Test
    fun classifierRecognizesCybersecurityDocumentsWithoutCloudServices() {
        val result = DocumentClassifier.classify(
            TextPreprocessor.preprocess(
                "Cybersecurity threat detection uses firewall rules, malware analysis, and intrusion detection."
            )
        )

        assertEquals("Cybersecurity", result.primaryLabel)
        assertTrue(result.confidence > 0f)
    }

    @Test
    fun topicsAreDiscoveredAcrossProfilesFromSeparateImportTimesAndDeduplicated() {
        val firstImport = TopicDocumentProfile(
            fileId = 1,
            labels = setOf("Machine Learning"),
            keywords = mapOf("machine learning" to 1f, "neural network" to 0.9f, "gradient descent" to 0.8f)
        )
        val laterImport = TopicDocumentProfile(
            fileId = 2,
            labels = setOf("Artificial Intelligence", "Machine Learning"),
            keywords = mapOf("machine learning" to 0.9f, "neural network" to 1f, "training data" to 0.7f)
        )
        val unrelated = TopicDocumentProfile(
            fileId = 3,
            labels = setOf("Finance"),
            keywords = mapOf("balance sheet" to 1f, "cash flow" to 0.9f, "invoice" to 0.8f)
        )

        val topics = TopicDiscoveryEngine.discover(listOf(firstImport, laterImport, unrelated))

        assertEquals(1, topics.size)
        assertEquals(setOf(1L, 2L), topics.single().members.map { it.fileId }.toSet())
        assertEquals(
            topics.map { it.displayName.lowercase() }.distinct().size,
            topics.size
        )
        assertTrue(TopicDiscoveryEngine.discover(listOf(unrelated)).isEmpty())
    }

    @Test
    fun recommendationsPreferSimilarFolderAndApplyAcceptedFeedback() {
        val document = RecommendationDocumentProfile(
            fileId = 10,
            labels = setOf("Machine Learning"),
            keywords = mapOf("machine learning" to 1f, "neural network" to 0.9f),
            topicIds = setOf(4)
        )
        val folders = listOf(
            RecommendationFolderProfile(
                folderId = 1,
                name = "Research",
                path = "Documents / Research",
                documents = listOf(
                    RecommendationDocumentProfile(
                        fileId = 11,
                        labels = setOf("Machine Learning"),
                        keywords = document.keywords,
                        topicIds = setOf(4)
                    )
                )
            ),
            RecommendationFolderProfile(
                folderId = 2,
                name = "Finance",
                path = "Documents / Finance",
                documents = listOf(
                    RecommendationDocumentProfile(
                        fileId = 12,
                        labels = setOf("Finance"),
                        keywords = mapOf("cash flow" to 1f),
                        topicIds = emptySet()
                    )
                )
            )
        )

        val recommendation = FolderRecommendationEngine.recommend(
            document = document,
            folders = folders,
            feedback = listOf(FolderFeedbackSignal(folderId = 1, accepted = true))
        )

        assertEquals(1L, recommendation.primary?.folderId)
        assertTrue(recommendation.primary?.reasons?.isNotEmpty() == true)
        assertFalse(recommendation.primary?.isNewFolder == true)
    }

    @Test
    fun recommendationSuggestsNewFolderWhenExistingFoldersAreUnrelated() {
        val result = FolderRecommendationEngine.recommend(
            document = RecommendationDocumentProfile(
                fileId = 20,
                labels = setOf("Cryptography"),
                keywords = mapOf("public key" to 1f, "encryption" to 0.8f),
                topicIds = emptySet()
            ),
            folders = listOf(
                RecommendationFolderProfile(
                    folderId = 8,
                    name = "Invoices",
                    path = "Documents / Invoices",
                    documents = emptyList()
                )
            ),
            feedback = emptyList()
        )

        assertTrue(result.primary?.isNewFolder == true)
        assertEquals("Cryptography", result.primary?.folderName)
    }

    @Test
    fun recommendationConfidentlyClassifiedDocumentUsesSubject() {
        val document = RecommendationDocumentProfile(
            fileId = 30,
            labels = setOf("Computer Networks"),
            keywords = mapOf("tcp packet" to 1f, "router" to 0.8f),
            topicIds = emptySet()
        )
        val result = FolderRecommendationEngine.recommend(
            document = document,
            folders = emptyList(),
            feedback = emptyList()
        )

        assertTrue(result.primary?.isNewFolder == true)
        assertEquals("Computer Networks", result.primary?.folderName)
    }

    @Test
    fun recommendationLowConfidenceDocumentWithMeaningfulKeywordsCreatesNewFolder() {
        // Document with LOW_CONFIDENCE / Other/Unknown, but meaningful extracted keywords
        val document = RecommendationDocumentProfile(
            fileId = 31,
            labels = setOf(DocumentClassifier.UNKNOWN_LABEL),
            keywords = mapOf("electricity billing" to 1f, "meter reading" to 0.8f),
            topicIds = emptySet()
        )
        val result = FolderRecommendationEngine.recommend(
            document = document,
            folders = emptyList(),
            feedback = emptyList()
        )

        assertTrue(result.primary?.isNewFolder == true)
        assertEquals("Electricity Billing", result.primary?.folderName)
    }

    @Test
    fun recommendationLowConfidenceDocumentWithNoUsableKeywordsHasNoSuggestion() {
        // Document with LOW_CONFIDENCE and empty keywords
        val document = RecommendationDocumentProfile(
            fileId = 32,
            labels = setOf(DocumentClassifier.UNKNOWN_LABEL),
            keywords = emptyMap(),
            topicIds = emptySet()
        )
        val result = FolderRecommendationEngine.recommend(
            document = document,
            folders = emptyList(),
            feedback = emptyList()
        )

        assertEquals(null, result.primary)
        assertEquals(null, result.suggestedNewFolderName)
    }

    @Test
    fun recommendationLowConfidenceDocumentReusesExistingSuitableFolder() {
        val document = RecommendationDocumentProfile(
            fileId = 33,
            labels = setOf(DocumentClassifier.UNKNOWN_LABEL),
            keywords = mapOf("medical report" to 1f, "prescription" to 0.9f),
            topicIds = setOf(12)
        )
        val existingFolder = RecommendationFolderProfile(
            folderId = 5,
            name = "Medical Report",
            path = "Documents / Medical Report",
            documents = listOf(
                RecommendationDocumentProfile(
                    fileId = 15,
                    labels = setOf(DocumentClassifier.UNKNOWN_LABEL),
                    keywords = mapOf("medical report" to 1f, "prescription" to 0.8f),
                    topicIds = setOf(12)
                )
            )
        )
        val result = FolderRecommendationEngine.recommend(
            document = document,
            folders = listOf(existingFolder),
            feedback = listOf(FolderFeedbackSignal(folderId = 5, accepted = true))
        )

        assertEquals(5L, result.primary?.folderId)
        assertFalse(result.primary?.isNewFolder == true)
        assertEquals("Medical Report", result.primary?.folderName)
    }
}
