package com.example.intelligentfileorganizer.data.repository

import android.net.Uri
import com.example.intelligentfileorganizer.domain.analysis.AnalysisRepository
import com.example.intelligentfileorganizer.domain.analysis.DiscoveredTopicView
import com.example.intelligentfileorganizer.domain.analysis.DocumentClassifier
import com.example.intelligentfileorganizer.domain.analysis.DocumentIntelligenceRepository
import com.example.intelligentfileorganizer.domain.analysis.DocumentIntelligenceSnapshot
import com.example.intelligentfileorganizer.domain.analysis.FolderFeedbackSignal
import com.example.intelligentfileorganizer.domain.analysis.FolderRecommendationEngine
import com.example.intelligentfileorganizer.domain.analysis.FolderRecommendationResult
import com.example.intelligentfileorganizer.domain.analysis.KeywordExtractor
import com.example.intelligentfileorganizer.domain.analysis.RecommendationDocumentProfile
import com.example.intelligentfileorganizer.domain.analysis.RecommendationFolderProfile
import com.example.intelligentfileorganizer.domain.analysis.StoredClassification
import com.example.intelligentfileorganizer.domain.analysis.StoredClassificationLabel
import com.example.intelligentfileorganizer.domain.analysis.StoredDocumentText
import com.example.intelligentfileorganizer.domain.analysis.StoredKeyword
import com.example.intelligentfileorganizer.domain.analysis.StoredRecommendationFeedback
import com.example.intelligentfileorganizer.domain.analysis.TextPreprocessor
import com.example.intelligentfileorganizer.domain.analysis.TopicDiscoveryEngine
import com.example.intelligentfileorganizer.domain.analysis.TopicDocumentProfile
import com.example.intelligentfileorganizer.domain.analysis.TopicDocumentSummary
import com.example.intelligentfileorganizer.domain.analyzer.DocumentAnalysisResult
import com.example.intelligentfileorganizer.domain.analyzer.DocumentAnalysisStatus
import com.example.intelligentfileorganizer.domain.analyzer.DocumentAnalyzer
import com.example.intelligentfileorganizer.domain.model.FileItem
import com.example.intelligentfileorganizer.domain.model.FolderItem
import com.example.intelligentfileorganizer.util.AppResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class RoomDocumentIntelligenceRepository(
    private val documentAnalyzer: DocumentAnalyzer,
    private val analysisRepository: AnalysisRepository,
    private val fileRepository: FileRepository,
    private val folderRepository: FolderRepository
) : DocumentIntelligenceRepository {

    private val processingMutex = Mutex()

    override suspend fun analyzeFile(
        fileId: Long,
        extraction: DocumentAnalysisResult?
    ): AppResult<DocumentIntelligenceSnapshot> = processingMutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                val file = fileRepository.getFileById(fileId)
                    ?: return@withContext AppResult.Error("The file could not be found.")
                val result = extraction ?: documentAnalyzer.analyze(
                    Uri.parse(file.documentUri),
                    file.mimeType
                )
                if (!result.isPersistable()) {
                    return@withContext AppResult.Error(
                        result.errorMessage ?: analysisFailureMessage(result.status)
                    )
                }

                val priorKeywords = analysisRepository.getAllKeywords()
                    .filter { it.fileId != fileId }
                val documentFrequencies = priorKeywords
                    .groupBy { it.keyword.trim().lowercase() }
                    .mapValues { (_, rows) -> rows.map { it.fileId }.distinct().size }
                val corpusDocumentCount = priorKeywords.map { it.fileId }.distinct().size
                val processed = withContext(Dispatchers.Default) {
                    val prepared = TextPreprocessor.preprocess(result.extractedText.orEmpty())
                    val keywords = KeywordExtractor.extract(
                        prepared,
                        corpusDocumentCount,
                        documentFrequencies
                    )
                    prepared to (keywords to DocumentClassifier.classify(prepared))
                }
                val prepared = processed.first
                val keywords = processed.second.first.map {
                    StoredKeyword(fileId = fileId, keyword = it.text, weight = it.weight)
                }
                val classification = processed.second.second
                val now = System.currentTimeMillis()
                analysisRepository.saveDocumentAnalysis(
                    text = StoredDocumentText(
                        fileId = fileId,
                        extractedText = result.extractedText,
                        status = result.status.name,
                        source = result.source.name,
                        characterCount = result.characterCount,
                        truncated = result.truncated,
                        truncatedByPageLimit = result.truncatedByPageLimit,
                        truncatedByCharacterLimit = result.truncatedByCharacterLimit,
                        analyzedAt = now
                    ),
                    classification = StoredClassification(
                        fileId = fileId,
                        label = classification.primaryLabel,
                        confidence = classification.confidence,
                        status = classification.status,
                        method = DocumentClassifier.METHOD,
                        classifiedAt = now
                    ),
                    labels = classification.labels.map {
                        StoredClassificationLabel(
                            fileId = fileId,
                            label = it.label,
                            confidence = it.confidence,
                            isPrimary = it.isPrimary
                        )
                    },
                    keywords = keywords
                )
                rebuildTopics()
                snapshot(fileId, prepared)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: OutOfMemoryError) {
                AppResult.Error("There is not enough memory to analyze this document.", error)
            } catch (error: Exception) {
                AppResult.Error(
                    "Document analysis could not be completed: ${error.localizedMessage ?: "Unknown error"}",
                    error
                )
            }
        }
    }

    override suspend fun getSnapshot(fileId: Long): AppResult<DocumentIntelligenceSnapshot> =
        withContext(Dispatchers.IO) {
            try {
                snapshot(fileId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                AppResult.Error(
                    "Document analysis could not be loaded: ${error.localizedMessage ?: "Unknown error"}",
                    error
                )
            }
        }

    override suspend fun recommendIncoming(
        extraction: DocumentAnalysisResult
    ): AppResult<FolderRecommendationResult> = withContext(Dispatchers.IO) {
        if (extraction.status != DocumentAnalysisStatus.SUCCESS ||
            extraction.extractedText.isNullOrBlank()
        ) {
            return@withContext AppResult.Error(
                extraction.errorMessage ?: "The document does not contain enough readable text to organize automatically."
            )
        }

        try {
            val allKeywords = analysisRepository.getAllKeywords()
            val documentFrequencies = allKeywords
                .groupBy { it.keyword.trim().lowercase() }
                .mapValues { (_, rows) -> rows.map { it.fileId }.distinct().size }
            val corpusDocumentCount = allKeywords.map { it.fileId }.distinct().size
            val processed = withContext(Dispatchers.Default) {
                val prepared = TextPreprocessor.preprocess(extraction.extractedText)
                val keywords = KeywordExtractor.extract(
                    prepared,
                    corpusDocumentCount,
                    documentFrequencies
                )
                prepared to (keywords to DocumentClassifier.classify(prepared))
            }
            val classification = processed.second.second

            val files = fileRepository.getAllFiles()
            val folders = folderRepository.getAllFoldersWithPaths()
            val keywordProfiles = allKeywords.groupBy { it.fileId }
                .mapValues { (_, rows) -> rows.associate { it.keyword to it.weight } }
            val labels = analysisRepository.getAllClassificationLabels()
                .groupBy { it.fileId }
                .mapValues { (_, rows) -> rows.mapTo(mutableSetOf()) { it.label } }
            val incomingFileId = Long.MIN_VALUE
            val incomingKeywords = processed.second.first.associate { it.text to it.weight }
            val incomingLabels = classification.labels.mapTo(mutableSetOf()) { it.label }
            val topicProfiles = files.map { file ->
                TopicDocumentProfile(
                    fileId = file.id,
                    labels = labels[file.id].orEmpty(),
                    keywords = keywordProfiles[file.id].orEmpty()
                )
            } + TopicDocumentProfile(
                fileId = incomingFileId,
                labels = incomingLabels,
                keywords = incomingKeywords
            )
            val discoveredTopics = withContext(Dispatchers.Default) {
                TopicDiscoveryEngine.discover(topicProfiles)
            }
            val topicIdsByFile = analysisRepository.getAllTopicMembers()
                .groupBy { it.fileId }
                .mapValues { (_, rows) -> rows.mapTo(mutableSetOf()) { it.topicId } }
                .toMutableMap()
            var incomingTopicIndex = 0L
            discoveredTopics.forEach { topic ->
                if (topic.members.any { it.fileId == incomingFileId }) {
                    val virtualTopicId = Long.MIN_VALUE + incomingTopicIndex++
                    topic.members.forEach { member ->
                        topicIdsByFile.getOrPut(member.fileId) { mutableSetOf() } += virtualTopicId
                    }
                }
            }
            val incomingDocument = RecommendationDocumentProfile(
                fileId = incomingFileId,
                labels = incomingLabels,
                keywords = incomingKeywords,
                topicIds = topicIdsByFile[incomingFileId].orEmpty()
            )
            val filesByFolder = files.groupBy { it.folderId }
            val recommendationFolders = folders.map { folder ->
                RecommendationFolderProfile(
                    folderId = folder.id,
                    name = folder.name,
                    path = folder.readablePath,
                    documents = filesByFolder[folder.id].orEmpty().map { file ->
                        RecommendationDocumentProfile(
                            fileId = file.id,
                            labels = labels[file.id].orEmpty(),
                            keywords = keywordProfiles[file.id].orEmpty(),
                            topicIds = topicIdsByFile[file.id].orEmpty()
                        )
                    }
                )
            }
            val feedback = analysisRepository.getAllRecommendationFeedback()
                .map { FolderFeedbackSignal(it.folderId, it.accepted) }
            val recommendation = withContext(Dispatchers.Default) {
                FolderRecommendationEngine.recommend(
                    document = incomingDocument,
                    folders = recommendationFolders,
                    feedback = feedback
                )
            }
            if (recommendation.primary == null && recommendation.suggestedNewFolderName.isNullOrBlank()) {
                return@withContext AppResult.Error(
                    "The document's subject is unclear. The original was left untouched."
                )
            }
            AppResult.Success(recommendation)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            AppResult.Error(
                "A destination could not be selected: ${error.localizedMessage ?: "Unknown error"}",
                error
            )
        }
    }

    override suspend fun getAvailableFolders(): List<FolderItem> =
        folderRepository.getAllFoldersWithPaths()

    override suspend fun recordRecommendationFeedback(
        fileId: Long,
        folderId: Long,
        accepted: Boolean
    ) {
        require(fileRepository.getFileById(fileId) != null) { "The file no longer exists." }
        require(folderRepository.getFolderById(folderId) != null) { "The selected folder no longer exists." }
        require(analysisRepository.getDocumentText(fileId) != null) {
            "Analyze the file before recording recommendation feedback."
        }
        analysisRepository.addRecommendationFeedback(
            StoredRecommendationFeedback(
                fileId = fileId,
                folderId = folderId,
                accepted = accepted,
                createdAt = System.currentTimeMillis()
            )
        )
    }

    override suspend fun moveFileToFolder(fileId: Long, folderId: Long): AppResult<FileItem> =
        fileRepository.moveFileToFolder(fileId, folderId)

    override suspend fun createFolderAndMove(
        fileId: Long,
        folderName: String,
        parentFolderId: Long?
    ): AppResult<FileItem> {
        return when (val created = folderRepository.createFolder(folderName, parentFolderId)) {
            is AppResult.Success -> {
                when (val moved = fileRepository.moveFileToFolder(fileId, created.data.id)) {
                    is AppResult.Success -> moved
                    is AppResult.Error -> {
                        val cleanup = folderRepository.previewFolderDeletion(created.data.id)
                        if (cleanup is AppResult.Success) {
                            val deleted = fileRepository.deleteFolder(created.data.id, cleanup.data)
                            if (deleted is AppResult.Error) {
                                return AppResult.Error(
                                    "${moved.message} The unused folder could not be removed: ${deleted.message}",
                                    deleted.cause
                                )
                            }
                        }
                        moved
                    }
                    AppResult.Loading -> AppResult.Error("The file move did not complete.")
                }
            }
            is AppResult.Error -> AppResult.Error(created.message, created.cause)
            AppResult.Loading -> AppResult.Error("The destination folder could not be created.")
        }
    }

    private suspend fun rebuildTopics() {
        val keywords = analysisRepository.getAllKeywords()
        val labels = analysisRepository.getAllClassificationLabels()
            .groupBy { it.fileId }
            .mapValues { (_, rows) -> rows.mapTo(mutableSetOf()) { it.label } }
        val profiles = keywords.groupBy { it.fileId }.map { (fileId, rows) ->
            TopicDocumentProfile(
                fileId = fileId,
                labels = labels[fileId].orEmpty(),
                keywords = rows.associate { it.keyword to it.weight }
            )
        }
        val clusters = withContext(Dispatchers.Default) {
            TopicDiscoveryEngine.discover(profiles)
        }
        analysisRepository.replaceAllTopicClusters(clusters)
    }

    private suspend fun snapshot(
        fileId: Long,
        preparedText: com.example.intelligentfileorganizer.domain.analysis.PreparedText? = null
    ): AppResult<DocumentIntelligenceSnapshot> {
        val file = fileRepository.getFileById(fileId)
            ?: return AppResult.Error("The file could not be found.")
        val storedText = analysisRepository.getDocumentText(fileId)
        val classification = analysisRepository.getClassification(fileId)
        val storedLabels = analysisRepository.getClassificationLabels(fileId)
        val keywords = analysisRepository.getKeywords(fileId)
        val allKeywords = analysisRepository.getAllKeywords()
        val allLabels = analysisRepository.getAllClassificationLabels()
        val allMembers = analysisRepository.getAllTopicMembers()
        val allTopics = analysisRepository.getTopics()
        val feedback = analysisRepository.getAllRecommendationFeedback()
        val files = fileRepository.getAllFiles()
        val folders = folderRepository.getAllFoldersWithPaths()

        val keywordProfiles = allKeywords.groupBy { it.fileId }
            .mapValues { (_, rows) -> rows.associate { it.keyword to it.weight } }
        val labelProfiles = allLabels.groupBy { it.fileId }
            .mapValues { (_, rows) -> rows.mapTo(mutableSetOf()) { it.label } }
        val topicsByFile = allMembers.groupBy { it.fileId }
            .mapValues { (_, rows) -> rows.mapTo(mutableSetOf()) { it.topicId } }
        val recommendationDocument = RecommendationDocumentProfile(
            fileId = fileId,
            labels = labelProfiles[fileId].orEmpty(),
            keywords = keywordProfiles[fileId].orEmpty(),
            topicIds = topicsByFile[fileId].orEmpty()
        )
        val filesByFolder = files.groupBy { it.folderId }
        val recommendationFolders = folders.map { folder ->
            RecommendationFolderProfile(
                folderId = folder.id,
                name = folder.name,
                path = folder.readablePath,
                documents = filesByFolder[folder.id].orEmpty().map { existing ->
                    RecommendationDocumentProfile(
                        fileId = existing.id,
                        labels = labelProfiles[existing.id].orEmpty(),
                        keywords = keywordProfiles[existing.id].orEmpty(),
                        topicIds = topicsByFile[existing.id].orEmpty()
                    )
                }
            )
        }
        val recommendations = if (
            recommendationDocument.labels.isNotEmpty() || recommendationDocument.keywords.isNotEmpty()
        ) {
            withContext(Dispatchers.Default) {
                FolderRecommendationEngine.recommend(
                    document = recommendationDocument,
                    folders = recommendationFolders,
                    feedback = feedback.map { FolderFeedbackSignal(it.folderId, it.accepted) }
                )
            }
        } else {
            null
        }

        val filesById = files.associateBy { it.id }
        val membersByTopic = allMembers.groupBy { it.topicId }
        val topicViews = allTopics.map { topic ->
            DiscoveredTopicView(
                id = topic.id,
                displayName = topic.displayName,
                summaryWords = topic.summaryWords,
                documents = membersByTopic[topic.id].orEmpty()
                    .mapNotNull { member -> filesById[member.fileId]?.let { it.toTopicSummary() } }
            )
        }
        val finalLabels = storedLabels.ifEmpty {
            listOfNotNull(classification?.let {
                StoredClassificationLabel(
                    fileId = fileId,
                    label = it.label,
                    confidence = it.confidence,
                    isPrimary = true
                )
            })
        }
        return AppResult.Success(
            DocumentIntelligenceSnapshot(
                file = file,
                extractionStatus = storedText?.status,
                extractedCharacterCount = storedText?.characterCount ?: preparedText?.normalizedText?.length ?: 0,
                classification = classification,
                classificationLabels = finalLabels,
                keywords = keywords,
                topics = topicViews,
                recommendations = recommendations,
                folders = folders,
                isAnalyzed = storedText != null
            )
        )
    }

    private fun DocumentAnalysisResult.isPersistable(): Boolean =
        status == DocumentAnalysisStatus.SUCCESS ||
            status == DocumentAnalysisStatus.EMPTY ||
            status == DocumentAnalysisStatus.UNSUPPORTED_TYPE

    private fun analysisFailureMessage(status: DocumentAnalysisStatus): String = when (status) {
        DocumentAnalysisStatus.PERMISSION_DENIED ->
            "Access to the file was denied. Re-import it or grant access again."
        DocumentAnalysisStatus.PASSWORD_PROTECTED_PDF ->
            "This PDF is password-protected and cannot be analyzed."
        DocumentAnalysisStatus.FILE_TOO_LARGE ->
            "This file is too large to analyze."
        DocumentAnalysisStatus.UNREADABLE_FILE ->
            "The file could not be read. It may be damaged or unavailable."
        DocumentAnalysisStatus.UNSUPPORTED_TYPE ->
            "Text extraction is not supported for this file type."
        DocumentAnalysisStatus.MODEL_UNAVAILABLE ->
            "The on-device text recognition model is unavailable."
        DocumentAnalysisStatus.CANCELLED ->
            "Document analysis was cancelled."
        DocumentAnalysisStatus.SUCCESS, DocumentAnalysisStatus.EMPTY,
        DocumentAnalysisStatus.UNEXPECTED_ERROR -> "Document analysis failed."
    }

    private fun FileItem.toTopicSummary() =
        TopicDocumentSummary(id, storedName, folderPath)
}
