package com.example.intelligentfileorganizer.domain.analysis

data class SubjectScore(
    val label: String,
    val confidence: Float,
    val isPrimary: Boolean
)

data class ClassificationOutcome(
    val primaryLabel: String,
    val confidence: Float,
    val status: String,
    val labels: List<SubjectScore>
)

object DocumentClassifier {
    const val UNKNOWN_LABEL = "Other/Unknown"
    const val METHOD = "weighted_keyword_baseline_v1"

    private val categoryTerms = linkedMapOf(
        "Computer Science" to listOf(
            "computer science", "computing", "software engineering", "computational theory",
            "compiler design", "programming language", "computer architecture"
        ),
        "Artificial Intelligence" to listOf(
            "artificial intelligence", "generative ai", "natural language processing",
            "computer vision", "machine intelligence", "large language model",
            "intelligent agent", "neural network", "neural networks"
        ),
        "Machine Learning" to listOf(
            "machine learning", "deep learning", "supervised learning", "unsupervised learning",
            "reinforcement learning", "gradient descent", "training data", "neural network", "neural networks",
            "random forest", "regression model", "classifier", "model training"
        ),
        "Computer Networks" to listOf(
            "computer network", "network protocol", "tcp", "ip", "router", "packet",
            "osi model", "ethernet", "subnet", "domain name system", "http"
        ),
        "Cryptography" to listOf(
            "cryptography", "cryptographic", "encryption", "decryption", "cipher",
            "public key", "symmetric key", "rsa", "aes", "hash function",
            "digital signature", "elliptic curve", "key exchange"
        ),
        "Cybersecurity" to listOf(
            "cybersecurity", "cyber security", "information security", "computer security",
            "network security", "security policy", "threat detection", "malware analysis",
            "phishing", "firewall", "intrusion detection", "vulnerability management",
            "security awareness"
        ),
        "Data Structures and Algorithms" to listOf(
            "data structure", "algorithm", "linked list", "binary tree", "graph traversal",
            "dynamic programming", "sorting algorithm", "search algorithm", "time complexity",
            "space complexity", "big o", "stack", "queue"
        ),
        "DBMS" to listOf(
            "database management system", "dbms", "relational database", "structured query language",
            "sql", "database normalization", "database transaction", "database index",
            "database query", "nosql", "postgresql", "mysql"
        ),
        "Mathematics" to listOf(
            "mathematics", "calculus", "linear algebra", "differential equation", "probability",
            "statistics", "theorem", "integral", "derivative", "matrix", "geometry", "polynomial"
        ),
        "Operating Systems" to listOf(
            "operating system", "kernel", "process scheduling", "thread synchronization",
            "virtual memory", "deadlock", "file system", "semaphore", "paging", "scheduler"
        ),
        "Programming" to listOf(
            "programming", "source code", "debugging", "python", "java", "kotlin", "c++", "c#",
            "function", "variable", "software development", "application programming interface"
        ),
        "Electronics" to listOf(
            "electronics", "electronic circuit", "resistor", "capacitor", "semiconductor",
            "transistor", "voltage", "current", "diode", "microcontroller", "circuit board"
        ),
        "IoT" to listOf(
            "internet of things", "iot", "smart home", "sensor network", "mqtt",
            "embedded device", "edge computing", "telemetry", "arduino", "esp32"
        ),
        "Finance" to listOf(
            "finance", "financial", "accounting", "balance sheet", "cash flow", "investment",
            "interest rate", "loan", "tax return", "invoice", "budget", "portfolio", "revenue"
        ),
        "Education" to listOf(
            "education", "curriculum", "lesson plan", "learning objective", "assessment",
            "syllabus", "assignment", "lecture", "student", "pedagogy", "course material"
        ),
        "Personal Documents" to listOf(
            "personal document", "resume", "curriculum vitae", "passport", "birth certificate",
            "drivers license", "medical record", "utility bill", "bank statement",
            "insurance policy", "identity card", "certificate"
        ),
        "Work Documents" to listOf(
            "work document", "project plan", "meeting minutes", "business proposal",
            "quarterly report", "business plan", "contract", "timesheet", "deliverable",
            "requirements specification", "performance review"
        ),
        "General" to listOf(
            "research paper", "technical report", "white paper", "overview", "summary",
            "documentation", "user guide", "annual report", "introduction"
        )
    )

    private val highlySpecificTerms = setOf(
        "rsa", "aes", "dbms", "iot", "passport", "invoice", "resume", "curriculum vitae",
        "balance sheet", "deadlock", "gradient descent", "neural network", "sql"
    )

    fun classify(preparedText: PreparedText): ClassificationOutcome {
        val scores = categoryTerms.mapValues { (_, terms) ->
            terms.sumOf { term ->
                val count = preparedText.featureCounts[term] ?: return@sumOf 0.0
                val unitWeight = if (' ' in term) PHRASE_WEIGHT else TOKEN_WEIGHT
                unitWeight * count.coerceAtMost(MAX_TERM_FREQUENCY)
            }
        }.filterValues { it > 0.0 }
        val ranked = scores.entries.sortedWith(
            compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key }
        )
        val best = ranked.firstOrNull()
        if (best == null) return unknownClassification()

        val supportTerms = categoryTerms.getValue(best.key)
            .count { term -> (preparedText.featureCounts[term] ?: 0) > 0 }
        val hasSpecificEvidence = categoryTerms.getValue(best.key)
            .any { it in highlySpecificTerms && (preparedText.featureCounts[it] ?: 0) > 0 }
        val runnerUp = ranked.getOrNull(1)?.value ?: 0.0
        val confidence = (best.value / (best.value + runnerUp * RUNNER_UP_WEIGHT + CONFIDENCE_PRIOR))
            .toFloat()
            .coerceIn(0f, 1f)

        if (best.value < MIN_CATEGORY_SCORE ||
            (supportTerms < 2 && !hasSpecificEvidence) ||
            confidence < MIN_CONFIDENCE
        ) {
            return unknownClassification()
        }

        val relevant = ranked.filter { (label, score) ->
            label == best.key || (
                score >= MIN_SECONDARY_SCORE &&
                    score >= best.value * SECONDARY_SCORE_RATIO &&
                    score / (score + best.value + CONFIDENCE_PRIOR) >= MIN_SECONDARY_CONFIDENCE
                )
        }.take(MAX_SUBJECTS)
        val labels = relevant.map { (label, score) ->
            SubjectScore(
                label = label,
                confidence = (score / (score + runnerUp * RUNNER_UP_WEIGHT + CONFIDENCE_PRIOR))
                    .toFloat()
                    .coerceIn(0f, 1f),
                isPrimary = label == best.key
            )
        }
        return ClassificationOutcome(
            primaryLabel = best.key,
            confidence = confidence,
            status = "CLASSIFIED",
            labels = labels
        )
    }

    private fun unknownClassification() = ClassificationOutcome(
        primaryLabel = UNKNOWN_LABEL,
        confidence = 0f,
        status = "LOW_CONFIDENCE",
        labels = listOf(SubjectScore(UNKNOWN_LABEL, 0f, isPrimary = true))
    )

    private const val TOKEN_WEIGHT = 1.35
    private const val PHRASE_WEIGHT = 3.0
    private const val MAX_TERM_FREQUENCY = 3
    private const val MIN_CATEGORY_SCORE = 2.4
    private const val MIN_CONFIDENCE = 0.30f
    private const val MIN_SECONDARY_SCORE = 2.2
    private const val MIN_SECONDARY_CONFIDENCE = 0.18
    private const val SECONDARY_SCORE_RATIO = 0.20
    private const val RUNNER_UP_WEIGHT = 0.65
    private const val CONFIDENCE_PRIOR = 1.25
    private const val MAX_SUBJECTS = 3
}
