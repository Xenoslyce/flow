package io.github.aedev.flow.data.lyrics

import kotlin.math.ln
import kotlin.math.sqrt

/** One invented lyric fixture row (ULTRA-049 spike corpus). */
data class LyricFixture(
    val id: String,
    val themes: List<String>,
    val text: String,
)

/**
 * Arm A of the ULTRA-049 lyric spike, test source only: hook-deduplicated, word 1-2 gram TF-IDF
 * sparse retrieval plus an explicit negation-cue polarity veto. No model artifact ships; this
 * provides the sparse baseline and veto rules the compact encoder arm must beat.
 */
internal object LyricSparseSpike {
    private val SENTENCE_SPLIT = Regex("""(?<=[.!?])\s+|\n+""")
    private val CLAUSE_SPLIT = Regex("""[.,!?;:]+""")
    private val WORD = Regex("""[a-z0-9']+""")
    private val NEGATION_CUES =
        setOf(
            "never",
            "not",
            "no",
            "don't",
            "dont",
            "didn't",
            "didnt",
            "can't",
            "cant",
            "cannot",
            "won't",
            "wont",
            "nothing",
            "nobody",
            "nowhere",
            "neither",
            "nor",
            "without",
        )
    private val STOPWORDS =
        setOf(
            "the",
            "a",
            "an",
            "and",
            "or",
            "but",
            "if",
            "of",
            "to",
            "in",
            "on",
            "at",
            "by",
            "for",
            "from",
            "with",
            "as",
            "is",
            "was",
            "were",
            "be",
            "been",
            "am",
            "are",
            "it",
            "its",
            "this",
            "that",
            "these",
            "those",
            "my",
            "your",
            "his",
            "her",
            "our",
            "their",
            "we",
            "you",
            "he",
            "she",
            "they",
            "i",
            "me",
            "us",
            "them",
            "so",
            "than",
            "then",
            "there",
            "here",
            "while",
            "when",
            "where",
            "who",
            "what",
            "which",
        )
    private const val NEGATION_REACH = 3

    fun load(path: String = "/lyrics/synthetic-verses.tsv"): List<LyricFixture> {
        val stream = checkNotNull(javaClass.getResourceAsStream(path)) { "fixture corpus missing" }
        return stream
            .bufferedReader(Charsets.UTF_8)
            .readLines()
            .drop(1)
            .filter { it.isNotBlank() }
            .map { line ->
                val parts = line.split("\t", limit = 3)
                LyricFixture(parts[0], parts[1].split(",").map { it.trim() }, parts[2])
            }
    }

    /** Splits a lyric into sentences; repeated hook sentences keep only their first occurrence. */
    fun dedupeHook(text: String): String {
        val seen = HashSet<String>()
        return text
            .split(SENTENCE_SPLIT)
            .map { it.trim() }
            .filter { it.isNotEmpty() && seen.add(it.lowercase()) }
            .joinToString(" ")
    }

    /** (all sentences, unique sentences) to show how much of a lyric a repeated hook owns. */
    fun sentenceStats(text: String): Pair<Int, Int> {
        val sentences = text.split(SENTENCE_SPLIT).map { it.trim() }.filter { it.isNotEmpty() }
        return sentences.size to sentences.map { it.lowercase() }.toSet().size
    }

    fun tokens(text: String): List<String> =
        WORD
            .findAll(text.lowercase())
            .map { it.value }
            .toList()

    private fun contentTokens(words: List<String>): List<String> = words.filterNot { it in STOPWORDS || it in NEGATION_CUES }

    /** Content tokens negated by a cue in the same clause within [NEGATION_REACH] tokens. */
    fun negatedTokens(text: String): Set<String> {
        val out = HashSet<String>()
        for (clause in text.lowercase().split(CLAUSE_SPLIT)) {
            val words = tokens(clause)
            words.forEachIndexed { index, word ->
                if (word in NEGATION_CUES) {
                    words
                        .drop(index + 1)
                        .take(NEGATION_REACH)
                        .filter { it !in NEGATION_CUES && it !in STOPWORDS }
                        .forEach { out += it }
                }
            }
        }
        return out
    }

    /** Content tokens asserted affirmatively (not inside a cue's reach, not a cue itself). */
    fun affirmativeTokens(text: String): Set<String> {
        val out = HashSet<String>()
        for (clause in text.lowercase().split(CLAUSE_SPLIT)) {
            val words = tokens(clause)
            val negated = BooleanArray(words.size)
            words.forEachIndexed { index, word ->
                if (word in NEGATION_CUES) {
                    for (offset in 1..NEGATION_REACH) {
                        if (index + offset < words.size) negated[index + offset] = true
                    }
                }
            }
            words.forEachIndexed { index, word ->
                if (!negated[index] && word !in NEGATION_CUES && word !in STOPWORDS) out += word
            }
        }
        return out
    }

    /** Smoke polarity conflict: one text negates a content word the other asserts. */
    fun polarityConflict(
        a: String,
        b: String,
    ): Boolean {
        val negA = negatedTokens(a)
        val negB = negatedTokens(b)
        val affA = affirmativeTokens(a)
        val affB = affirmativeTokens(b)
        return (negA intersect affB).isNotEmpty() || (negB intersect affA).isNotEmpty()
    }

    private fun featureCounts(
        text: String,
        dedupeHooks: Boolean,
    ): Map<String, Int> {
        val source = if (dedupeHooks) dedupeHook(text) else text
        val words = contentTokens(tokens(source))
        val counts = HashMap<String, Int>()
        for (word in words) counts[word] = (counts[word] ?: 0) + 1
        for (index in 0 until words.size - 1) {
            val bigram = words[index] + "_" + words[index + 1]
            counts[bigram] = (counts[bigram] ?: 0) + 1
        }
        return counts
    }

    /** Sublinear TF-IDF over word 1-2 grams (hook-deduped by default); cosine similarity. */
    class SparseIndex(
        texts: List<String>,
        private val dedupeHooks: Boolean = true,
    ) {
        private val documents = texts.map { featureCounts(it, dedupeHooks) }
        private val documentFrequency = HashMap<String, Int>()

        init {
            for (document in documents) {
                for (feature in document.keys) {
                    documentFrequency[feature] = (documentFrequency[feature] ?: 0) + 1
                }
            }
        }

        private fun idf(feature: String): Double {
            val df = documentFrequency[feature] ?: 0
            return ln((documents.size + 1.0) / (df + 1.0)) + 1.0
        }

        private fun vector(text: String): Map<String, Double> {
            val raw =
                featureCounts(text, dedupeHooks)
                    .mapValues { (feature, count) -> (1.0 + ln(count.toDouble())) * idf(feature) }
            val norm = sqrt(raw.values.sumOf { it * it })
            if (norm == 0.0) return emptyMap()
            return raw.mapValues { (_, value) -> value / norm }
        }

        private val cached = HashMap<String, Map<String, Double>>()

        private fun cachedVector(text: String): Map<String, Double> = cached.getOrPut(text) { vector(text) }

        fun similarity(
            a: String,
            b: String,
        ): Double {
            val va = cachedVector(a)
            val vb = cachedVector(b)
            val (small, large) = if (va.size <= vb.size) va to vb else vb to va
            var dot = 0.0
            for ((feature, value) in small) dot += value * (large[feature] ?: 0.0)
            return dot
        }
    }

    data class ThemeGuess(
        val theme: String?,
        val topScore: Double,
        val margin: Double,
    )

    /** Nearest-theme classifier over sparse similarity with a score floor and top-two margin abstain. */
    fun classify(
        text: String,
        training: List<LyricFixture>,
        minScore: Double = 0.04,
        minMargin: Double = 0.01,
    ): ThemeGuess {
        val index = SparseIndex(training.map { it.text })
        val scores = HashMap<String, Double>()
        for (fixture in training) {
            // A polarity conflict with a candidate is a veto, never a near-match for its theme.
            if (polarityConflict(text, fixture.text)) continue
            val topTheme = fixture.themes.first()
            val score = index.similarity(text, fixture.text)
            scores[topTheme] = maxOf(scores[topTheme] ?: 0.0, score)
        }
        val ranked = scores.entries.sortedByDescending { it.value }
        val top = ranked.firstOrNull() ?: return ThemeGuess(null, 0.0, 0.0)
        val second = ranked.getOrNull(1)?.value ?: 0.0
        val margin = top.value - second
        val theme = if (top.value < minScore || margin < minMargin) null else top.key
        return ThemeGuess(theme, top.value, margin)
    }
}
