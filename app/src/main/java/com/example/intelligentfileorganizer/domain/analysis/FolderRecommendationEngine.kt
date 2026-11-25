package com.example.intelligentfileorganizer.domain.analysis

data class RecommendationDocumentProfile(
    val fileId: Long,
    val labels: Set<String>,
    val keywords: Map<String, Float>,
    val topicIds: Set<Long>
)

data class RecommendationFolderProfile(
    val folderId: Long,
    val name: String,
    val path: String,
    val documents: List<RecommendationDocumentProfile>
)

data class FolderFeedbackSignal(
    val folderId: Long,
    val accepted: Boolean
)

data class FolderRecommendation(
    val folderId: Long?,
    val folderName: String,
    val folderPath: String,
    val isNewFolder: Boolean,
    val score: Float,
    val reasons: List<String>
)

data class FolderRecommendationResult(
    val primary: FolderRecommendation?,
    val alternatives: List<FolderRecommendation>,
    val suggestedNewFolderName: String?
)

object FolderRecommendationEngine {
    fun recommend(
        document: RecommendationDocumentProfile,
        folders: List<RecommendationFolderProfile>,
        feedback: List<FolderFeedbackSignal>
    ): FolderRecommendationResult {
        val existing = folders.mapNotNull { folder ->
            val siblingDocuments = folder.documents.filter { it.fileId != document.fileId }
            val keywordSimilarity = siblingDocuments.maxOfOrNull {
                weightedJaccard(document.keywords, it.keywords)
            } ?: 0f
            val subjectSimilarity = if (siblingDocuments.isEmpty()) 0f else {
                siblingDocuments.maxOf { subjectOverlap(document.labels, it.labels) }
            }
            val topicSimilarity = if (document.topicIds.isEmpty()) 0f else {
                siblingDocuments.maxOfOrNull { sibling ->
                    val union = document.topicIds union sibling.topicIds
                    if (union.isEmpty()) 0f else {
                        (document.topicIds intersect sibling.topicIds).size.toFloat() / union.size
                    }
                } ?: 0f
            }
            val nameSimilarity = folderNameOverlap(folderName = folder.name, document = document)
            val baseScore = keywordSimilarity * KEYWORD_WEIGHT +
                subjectSimilarity * SUBJECT_WEIGHT +
                topicSimilarity * TOPIC_WEIGHT +
                nameSimilarity * NAME_WEIGHT
            val folderFeedback = feedback.filter { it.folderId == folder.folderId }
            val accepted = folderFeedback.count { it.accepted }
            val rejected = folderFeedback.size - accepted
            val feedbackAdjustment = if (folderFeedback.isEmpty()) 0f else {
                ((accepted - rejected).toFloat() / (folderFeedback.size + FEEDBACK_SMOOTHING))
                    .coerceIn(-1f, 1f) * MAX_FEEDBACK_ADJUSTMENT
            }
            val score = (baseScore + feedbackAdjustment).coerceIn(0f, 1f)
            if (score < MIN_EXISTING_FOLDER_SCORE) return@mapNotNull null

            val reasons = buildList {
                if (nameSimilarity >= MIN_REASON_SCORE) {
                    add("The folder name matches this document's subject or keywords.")
                }
                if (keywordSimilarity >= MIN_REASON_SCORE) {
                    add("It contains documents with similar keywords.")
                }
                if (subjectSimilarity >= MIN_REASON_SCORE) {
                    add("It contains documents with a related subject.")
                }
                if (topicSimilarity >= MIN_REASON_SCORE) {
                    add("It already contains documents in a shared topic.")
                }
                if (feedbackAdjustment > 0f) add("Your previous choices favor this folder.")
                if (feedbackAdjustment < 0f) add("Previous feedback lowers this folder's relevance.")
            }
            FolderRecommendation(
                folderId = folder.folderId,
                folderName = folder.name,
                folderPath = folder.path,
                isNewFolder = false,
                score = score,
                reasons = reasons.ifEmpty { listOf("Its combined subject and content relevance is the strongest available.") }
            )
        }.sortedWith(compareByDescending<FolderRecommendation> { it.score }.thenBy { it.folderPath })

        val newFolderName = suggestedFolderName(document)
        val newFolder = newFolderName?.let { name ->
            val bestExistingScore = existing.firstOrNull()?.score ?: 0f
            if (bestExistingScore >= STRONG_EXISTING_FOLDER_SCORE) {
                null
            } else {
                FolderRecommendation(
                    folderId = null,
                    folderName = name,
                    folderPath = "New folder",
                    isNewFolder = true,
                    score = if (existing.isEmpty()) NEW_FOLDER_SCORE else NEW_FOLDER_ALTERNATIVE_SCORE,
                    reasons = listOf(
                        "No existing folder is a strong match.",
                        "The name is based on the document's strongest subject or keywords."
                    )
                )
            }
        }
        val options = (existing.take(MAX_EXISTING_ALTERNATIVES) + listOfNotNull(newFolder))
            .sortedWith(compareByDescending<FolderRecommendation> { it.score }.thenBy { it.folderName })
        return FolderRecommendationResult(
            primary = options.firstOrNull(),
            alternatives = options.drop(1),
            suggestedNewFolderName = newFolderName
        )
    }

    private fun weightedJaccard(left: Map<String, Float>, right: Map<String, Float>): Float {
        val terms = left.keys union right.keys
        if (terms.isEmpty()) return 0f
        val intersection = terms.sumOf { term ->
            minOf(left[term] ?: 0f, right[term] ?: 0f).toDouble()
        }
        val union = terms.sumOf { term ->
            maxOf(left[term] ?: 0f, right[term] ?: 0f).toDouble()
        }
        return if (union <= 0.0) 0f else (intersection / union).toFloat()
    }

    private fun subjectOverlap(left: Set<String>, right: Set<String>): Float {
        val meaningfulLeft = left - NON_SPECIFIC_LABELS
        val meaningfulRight = right - NON_SPECIFIC_LABELS
        val union = meaningfulLeft union meaningfulRight
        return if (union.isEmpty()) 0f else {
            (meaningfulLeft intersect meaningfulRight).size.toFloat() / union.size
        }
    }

    private fun folderNameOverlap(
        folderName: String,
        document: RecommendationDocumentProfile
    ): Float {
        val folderTerms = TextPreprocessor.preprocess(folderName).tokens.toSet()
        if (folderTerms.isEmpty()) return 0f
        val documentTerms = buildSet {
            document.labels.forEach { addAll(TextPreprocessor.preprocess(it).tokens) }
            document.keywords.keys.forEach { addAll(TextPreprocessor.preprocess(it).tokens) }
        }.toSet()
        val shared = folderTerms intersect documentTerms
        return (shared.size.toFloat() / folderTerms.size).coerceIn(0f, 1f)
    }

    private fun suggestedFolderName(document: RecommendationDocumentProfile): String? {
        val subject = document.labels.firstOrNull { it !in NON_SPECIFIC_LABELS }
        if (subject != null) return subject
        val keyword = document.keywords.entries
            .sortedWith(compareByDescending<Map.Entry<String, Float>> { it.value }.thenBy { it.key })
            .firstOrNull()?.key
            ?: return null
        return keyword.split(' ').joinToString(" ") { word ->
            word.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        }
    }

    private val NON_SPECIFIC_LABELS =
        setOf("General", DocumentClassifier.UNKNOWN_LABEL)

    private const val KEYWORD_WEIGHT = 0.42f
    private const val SUBJECT_WEIGHT = 0.24f
    private const val TOPIC_WEIGHT = 0.18f
    private const val NAME_WEIGHT = 0.16f
    private const val MIN_EXISTING_FOLDER_SCORE = 0.16f
    private const val MIN_REASON_SCORE = 0.08f
    private const val FEEDBACK_SMOOTHING = 2
    private const val MAX_FEEDBACK_ADJUSTMENT = 0.14f
    private const val STRONG_EXISTING_FOLDER_SCORE = 0.52f
    private const val NEW_FOLDER_SCORE = 0.58f
    private const val NEW_FOLDER_ALTERNATIVE_SCORE = 0.38f
    private const val MAX_EXISTING_ALTERNATIVES = 3
}
