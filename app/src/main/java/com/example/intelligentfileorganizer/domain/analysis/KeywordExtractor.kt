package com.example.intelligentfileorganizer.domain.analysis

import kotlin.math.ln

data class ExtractedKeyword(
    val text: String,
    val weight: Float
)

object KeywordExtractor {
    fun extract(
        preparedText: PreparedText,
        corpusDocumentCount: Int,
        documentFrequencies: Map<String, Int>,
        limit: Int = MAX_KEYWORDS
    ): List<ExtractedKeyword> {
        require(limit > 0)
        if (preparedText.featureCounts.isEmpty()) return emptyList()

        val documentCount = corpusDocumentCount.coerceAtLeast(0)
        val scored = preparedText.featureCounts.map { (feature, count) ->
            val documentFrequency = documentFrequencies[feature]?.coerceAtLeast(0) ?: 0
            val idf = ln(
                (documentCount + 1.0) /
                    (documentFrequency.coerceAtMost(documentCount) + 1.0)
            ) + 1.0
            val termFrequency = 1.0 + ln(count.coerceAtLeast(1).toDouble())
            val phraseBoost = if (feature.contains(' ')) PHRASE_BOOST else 1.0
            feature to (termFrequency * idf * phraseBoost)
        }
        val maximum = scored.maxOf { it.second }.coerceAtLeast(1.0)
        return scored
            .sortedWith(compareByDescending<Pair<String, Double>> { it.second }.thenBy { it.first })
            .take(limit)
            .map { (text, score) -> ExtractedKeyword(text, (score / maximum).toFloat()) }
    }

    private const val MAX_KEYWORDS = 20
    private const val PHRASE_BOOST = 1.25
}
