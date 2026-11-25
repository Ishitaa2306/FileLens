package com.example.intelligentfileorganizer.domain.analysis

import kotlin.math.ceil
import kotlin.math.sqrt

object TopicDiscoveryEngine {
    fun discover(profiles: List<TopicDocumentProfile>): List<TopicClusterDraft> {
        val documents = profiles
            .distinctBy { it.fileId }
            .mapNotNull { profile ->
                val keywords = profile.keywords
                    .mapKeys { it.key.trim().lowercase() }
                    .filter { it.key.isNotBlank() && it.value > 0f }
                if (keywords.isEmpty()) null else TopicDocumentProfile(
                    fileId = profile.fileId,
                    labels = profile.labels.map { it.trim() }
                        .filter { it.isNotBlank() && it !in NON_TOPICAL_LABELS }
                        .toSet(),
                    keywords = keywords
                )
            }
            .sortedBy { it.fileId }
        if (documents.size < MIN_DOCUMENTS) return emptyList()

        val postings = mutableMapOf<String, MutableList<Int>>()
        documents.forEachIndexed { index, document ->
            document.keywords.keys.forEach { term -> postings.getOrPut(term) { mutableListOf() } += index }
        }
        val maximumPostingSize = maxOf(MIN_POSTING_SIZE, ceil(documents.size * MAX_DOCUMENT_FREQUENCY).toInt())
        val candidatePairs = LinkedHashSet<DocumentPair>()
        postingLoop@ for ((_, indices) in postings.toSortedMap()) {
            if (indices.size > maximumPostingSize) continue
            for (leftPosition in 0 until indices.lastIndex) {
                for (rightPosition in leftPosition + 1 until indices.size) {
                    candidatePairs += DocumentPair(indices[leftPosition], indices[rightPosition])
                    if (candidatePairs.size >= MAX_CANDIDATE_PAIRS) break@postingLoop
                }
            }
        }
        if (candidatePairs.isEmpty()) return emptyList()

        val similarities = mutableMapOf<DocumentPair, Float>()
        val unionFind = UnionFind(documents.size)
        candidatePairs.forEach { pair ->
            val similarity = similarity(documents[pair.first], documents[pair.second])
            if (similarity >= MIN_SIMILARITY) {
                similarities[pair] = similarity
                unionFind.union(pair.first, pair.second)
            }
        }

        val groups = documents.indices.groupBy(unionFind::find)
            .values
            .filter { it.size >= MIN_DOCUMENTS }
            .sortedBy { group -> documents[group.first()].fileId }

        val topicDrafts = groups.mapNotNull { group ->
            val members = group.map { documents[it] }
            val topicTerms = summarizeTerms(members)
            if (topicTerms.isEmpty()) return@mapNotNull null
            val displayName = topicTerms.take(2).joinToString(" ") { it.titleCase() }
            val summary = topicTerms.take(MAX_SUMMARY_TERMS).joinToString(", ")
            val memberDrafts = group.map { index ->
                val strongestConnection = group.asSequence()
                    .filter { it != index }
                    .mapNotNull { other -> similarities[DocumentPair.of(index, other)] }
                    .maxOrNull()
                    ?: MIN_SIMILARITY
                TopicMemberDraft(
                    fileId = documents[index].fileId,
                    score = strongestConnection.coerceIn(0f, 1f)
                )
            }
            TopicClusterDraft(displayName, summary, memberDrafts)
        }
        return disambiguateNames(topicDrafts)
    }

    private fun similarity(left: TopicDocumentProfile, right: TopicDocumentProfile): Float {
        val commonTerms = left.keywords.keys.intersect(right.keywords.keys)
        if (commonTerms.isEmpty()) return 0f
        val dotProduct = commonTerms.sumOf { term ->
            left.keywords.getValue(term).toDouble() * right.keywords.getValue(term).toDouble()
        }
        val leftMagnitude = sqrt(left.keywords.values.sumOf { it.toDouble() * it.toDouble() })
        val rightMagnitude = sqrt(right.keywords.values.sumOf { it.toDouble() * it.toDouble() })
        val cosine = if (leftMagnitude == 0.0 || rightMagnitude == 0.0) {
            0.0
        } else {
            dotProduct / (leftMagnitude * rightMagnitude)
        }
        val hasSubjectOverlap = left.labels.intersect(right.labels).isNotEmpty()
        if (commonTerms.size < MIN_SHARED_TERMS && cosine < MIN_STRONG_COSINE) return 0f
        return (cosine * KEYWORD_SIMILARITY_WEIGHT +
            if (hasSubjectOverlap) SUBJECT_SIMILARITY_WEIGHT else 0.0).toFloat().coerceIn(0f, 1f)
    }

    private fun summarizeTerms(members: List<TopicDocumentProfile>): List<String> {
        val documentFrequency = mutableMapOf<String, Int>()
        val totalWeight = mutableMapOf<String, Float>()
        members.forEach { member ->
            member.keywords.forEach { (term, weight) ->
                documentFrequency[term] = (documentFrequency[term] ?: 0) + 1
                totalWeight[term] = (totalWeight[term] ?: 0f) + weight
            }
        }
        return totalWeight.keys
            .filter { (documentFrequency[it] ?: 0) >= MIN_TOPIC_TERM_DOCUMENTS }
            .sortedWith(
                compareByDescending<String> { totalWeight.getValue(it) * (documentFrequency.getValue(it) + 1) }
                    .thenBy { it }
            )
    }

    private fun disambiguateNames(clusters: List<TopicClusterDraft>): List<TopicClusterDraft> {
        val used = mutableSetOf<String>()
        return clusters.mapIndexed { index, cluster ->
            var name = cluster.displayName
            var normalized = name.lowercase()
            if (!used.add(normalized)) {
                name = "$name ${index + 1}"
                normalized = name.lowercase()
                used += normalized
            }
            cluster.copy(displayName = name)
        }
    }

    private fun String.titleCase(): String =
        replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }

    private data class DocumentPair(val first: Int, val second: Int) {
        companion object {
            fun of(first: Int, second: Int) =
                if (first < second) DocumentPair(first, second) else DocumentPair(second, first)
        }
    }

    private class UnionFind(size: Int) {
        private val parents = IntArray(size) { it }
        private val ranks = IntArray(size)

        fun find(value: Int): Int {
            if (parents[value] != value) parents[value] = find(parents[value])
            return parents[value]
        }

        fun union(first: Int, second: Int) {
            val firstRoot = find(first)
            val secondRoot = find(second)
            if (firstRoot == secondRoot) return
            when {
                ranks[firstRoot] < ranks[secondRoot] -> parents[firstRoot] = secondRoot
                ranks[firstRoot] > ranks[secondRoot] -> parents[secondRoot] = firstRoot
                else -> {
                    parents[secondRoot] = firstRoot
                    ranks[firstRoot]++
                }
            }
        }
    }

    private const val MIN_DOCUMENTS = 2
    private const val MAX_CANDIDATE_PAIRS = 60_000
    private const val MIN_POSTING_SIZE = 3
    private const val MAX_DOCUMENT_FREQUENCY = 0.4
    private const val MIN_SHARED_TERMS = 2
    private const val MIN_STRONG_COSINE = 0.5
    private const val KEYWORD_SIMILARITY_WEIGHT = 0.78
    private const val SUBJECT_SIMILARITY_WEIGHT = 0.22
    private const val MIN_SIMILARITY = 0.30f
    private const val MIN_TOPIC_TERM_DOCUMENTS = 2
    private const val MAX_SUMMARY_TERMS = 5
    private val NON_TOPICAL_LABELS = setOf("General", DocumentClassifier.UNKNOWN_LABEL)
}
