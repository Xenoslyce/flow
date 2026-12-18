package io.github.aedev.flow.data.lyrics

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * Structural checks for the synthetic lyric fixture corpus (ULTRA-049 spike groundwork).
 * The corpus encodes the traps the semantic spike must survive: paraphrases with almost no
 * shared vocabulary, negation pairs with almost total overlap, and hooks that drown verses
 * when whole-lyric similarity is used. All texts are invented for tests; no real lyrics.
 */
class LyricsFixtureCorpusTest {
    private data class Fixture(
        val id: String,
        val themes: List<String>,
        val text: String,
    )

    private val fixtures: List<Fixture> by lazy {
        val stream = checkNotNull(javaClass.getResourceAsStream("/lyrics/synthetic-verses.tsv")) { "fixture corpus missing" }
        stream
            .bufferedReader(Charsets.UTF_8)
            .readLines()
            .drop(1)
            .filter { it.isNotBlank() }
            .map { line ->
                val parts = line.split("\t", limit = 3)
                Fixture(parts[0], parts[1].split(",").map { it.trim() }, parts[2])
            }
    }

    private fun tokens(text: String): Set<String> =
        text
            .lowercase()
            .replace(Regex("[^a-z0-9 ]"), " ")
            .split(" ")
            .filter { it.isNotBlank() }
            .toSet()

    private fun jaccard(
        a: String,
        b: String,
    ): Double {
        val ta = tokens(a)
        val tb = tokens(b)
        return (ta intersect tb).size.toDouble() / (ta union tb).size
    }

    private fun byId(id: String): Fixture = fixtures.single { it.id == id }

    @Test
    fun `corpus loads with unique ids and tagged themes`() {
        assertThat(fixtures.map { it.id }.toSet()).hasSize(fixtures.size)
        assertThat(fixtures.size).isAtLeast(18)
        assertThat(fixtures.all { it.themes.isNotEmpty() && it.text.isNotBlank() }).isTrue()
    }

    @Test
    fun `paraphrase pairs share almost no vocabulary`() {
        // Disjoint-vocabulary paraphrases: lexical retrieval has almost nothing to hold onto.
        assertThat(jaccard(byId("hometown_folk").text, byId("hometown_rap").text)).isLessThan(0.25)
        assertThat(jaccard(byId("leaving_train").text, byId("leaving_dawn").text)).isLessThan(0.25)
    }

    @Test
    fun `negation pairs overlap more than paraphrases`() {
        // never-left vs left-for-good share nearly every word with opposite meaning:
        // embedding cosine ranks them closest of all (measured in the spike experiments).
        val negation = jaccard(byId("never_left").text, byId("left_for_good").text)
        val paraphrase = jaccard(byId("hometown_folk").text, byId("hometown_rap").text)

        assertThat(negation).isGreaterThan(paraphrase)
    }

    @Test
    fun `hook fixture repeats its hook more than half its sentences`() {
        val text = byId("hook_verse").text
        val sentences = text.split(". ").filter { it.isNotBlank() }
        val hookSentences = sentences.count { it.contains("we shine all night long") }

        assertThat(hookSentences).isAtLeast(3)
        assertThat(hookSentences.toDouble() / sentences.size).isGreaterThan(0.5)
    }

    @Test
    fun `multi-label fixture carries two themes`() {
        assertThat(byId("mixed_leaving_grief").themes).containsExactly("LEAVING", "GRIEF").inOrder()
    }
}
