package com.example.intelligentfileorganizer.domain.analysis

import java.text.Normalizer
import java.util.Locale

data class PreparedText(
    val normalizedText: String,
    val tokens: List<String>,
    val featureCounts: Map<String, Int>
)

object TextPreprocessor {
    private val tokenPattern = Regex("[\\p{L}\\p{N}]+(?:[+#]+)?")
    private val combiningMarks = Regex("\\p{M}+")
    private val stopWords = setOf(
        "a", "about", "after", "all", "also", "an", "and", "any", "are", "as", "at",
        "be", "because", "been", "before", "being", "between", "both", "but", "by",
        "can", "could", "did", "do", "does", "during", "each", "for", "from", "further",
        "had", "has", "have", "he", "her", "here", "hers", "him", "his", "how", "i",
        "if", "in", "into", "is", "it", "its", "may", "might", "more", "most", "must",
        "no", "not", "of", "on", "one", "only", "or", "other", "our", "out", "over",
        "same", "she", "should", "so", "some", "such", "than", "that", "the", "their",
        "them", "then", "there", "these", "they", "this", "those", "through", "to",
        "too", "under", "up", "was", "we", "were", "what", "when", "where", "which",
        "while", "who", "will", "with", "would", "you", "your"
    )
    private val retainedShortTokens = setOf("ai", "db", "dbms", "ml", "os", "cv", "iot", "rsa", "aes")

    fun preprocess(text: String): PreparedText {
        val normalized = combiningMarks.replace(
            Normalizer.normalize(text, Normalizer.Form.NFKD).lowercase(Locale.ROOT),
            ""
        )
        val rawTokens = tokenPattern.findAll(normalized).map { it.value }.toList()
        val contentTokens = rawTokens.filter(::isMeaningfulToken)
        val features = linkedMapOf<String, Int>()

        contentTokens.forEach { token -> features[token] = (features[token] ?: 0) + 1 }
        for (size in 2..3) {
            rawTokens.windowed(size).forEach { window ->
                if (window.all(::isMeaningfulToken)) {
                    val phrase = window.joinToString(" ")
                    features[phrase] = (features[phrase] ?: 0) + 1
                }
            }
        }

        return PreparedText(
            normalizedText = normalized,
            tokens = contentTokens,
            featureCounts = features
        )
    }

    private fun isMeaningfulToken(token: String): Boolean =
        token !in stopWords && (token.length > 1 || token in retainedShortTokens)
}
