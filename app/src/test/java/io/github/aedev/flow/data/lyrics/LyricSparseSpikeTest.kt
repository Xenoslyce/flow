package io.github.aedev.flow.data.lyrics

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * Arm A baseline results on the invented lyric fixture corpus (ULTRA-049 spike): hook-deduped
 * sparse retrieval, explicit negation-veto smoke checks and a leave-one-out theme classifier
 * with abstention. No model ships; these numbers are the baseline the compact encoder arm must beat.
 */
class LyricSparseSpikeTest {
    private val fixtures = LyricSparseSpike.load()

    private fun byId(id: String): LyricFixture = fixtures.single { it.id == id }

    @Test
    fun `hook repetition is measured and removed before matching`() {
        val hook = byId("hook_verse").text
        val (all, unique) = LyricSparseSpike.sentenceStats(hook)

        assertThat(all).isGreaterThan(unique)
        assertThat(unique).isAtLeast(2)
        assertThat(LyricSparseSpike.dedupeHook(hook).length).isLessThan(hook.length)
    }

    @Test
    fun `hook repetition inflates similarity until hooks are deduped`() {
        val hook = byId("hook_verse").text
        val leaving = byId("leaving_train").text
        val weather = byId("weather_rain").text
        val rawIndex = LyricSparseSpike.SparseIndex(listOf(leaving, weather), dedupeHooks = false)
        val dedupedIndex = LyricSparseSpike.SparseIndex(listOf(leaving, weather), dedupeHooks = true)

        val rawLeaving = rawIndex.similarity(hook, leaving)
        val rawWeather = rawIndex.similarity(hook, weather)
        val dedupedLeaving = dedupedIndex.similarity(hook, leaving)
        val dedupedWeather = dedupedIndex.similarity(hook, weather)
        println("hook similarity raw: leaving=$rawLeaving weather=$rawWeather; deduped: leaving=$dedupedLeaving weather=$dedupedWeather")

        // The repeated hook contains "night", which pulls a raw lyric toward the weather control;
        // collapsing repeated hook sentences cuts that false pull.
        assertThat(rawWeather).isGreaterThan(rawLeaving)
        assertThat(dedupedWeather).isLessThan(rawWeather)
    }

    @Test
    fun `negation veto catches opposite pairs but not parallel scenes`() {
        val neverLeft = byId("never_left").text
        val leftForGood = byId("left_for_good").text

        assertThat(LyricSparseSpike.negatedTokens(neverLeft)).contains("left")
        assertThat(LyricSparseSpike.polarityConflict(neverLeft, leftForGood)).isTrue()
        assertThat(LyricSparseSpike.polarityConflict(byId("leaving_train").text, byId("leaving_dawn").text)).isFalse()
        println("negation conflict never_left vs left_for_good=${LyricSparseSpike.polarityConflict(neverLeft, leftForGood)}")
    }

    @Test
    fun `sparse similarity needs shared words and cannot bridge disjoint paraphrases`() {
        val index = LyricSparseSpike.SparseIndex(fixtures.map { it.text })

        val sharedWords =
            index.similarity(byId("hometown_rap").text, byId("hometown_paved").text)
        val disjointParaphrase =
            index.similarity(byId("night_neon").text, byId("night_bus").text)
        println("sparse shared-words pair=$sharedWords disjoint-vocab pair=$disjointParaphrase")

        assertThat(sharedWords).isGreaterThan(0.0)
        // night_neon and night_bus are the same theme with almost disjoint vocabulary: the
        // sparse arm scores zero, which is exactly the gap the compact encoder arm must close.
        assertThat(disjointParaphrase).isEqualTo(0.0)
    }

    @Test
    fun `leave-one-out theme classification reports coverage and precision with abstention`() {
        val confident = ArrayList<Pair<LyricFixture, String>>()
        var abstained = 0
        for (fixture in fixtures) {
            val training = fixtures.filter { it.id != fixture.id }
            val guess = LyricSparseSpike.classify(fixture.text, training)
            if (guess.theme == null) {
                abstained++
            } else {
                confident += fixture to guess.theme
            }
        }
        val correct = confident.count { (fixture, theme) -> theme in fixture.themes }
        val precision = if (confident.isEmpty()) 0.0 else correct.toDouble() / confident.size
        val coverage = confident.size.toDouble() / fixtures.size
        println(
            "sparse theme LOO: fixtures=${fixtures.size} confident=${confident.size} correct=$correct " +
                "precision=$precision coverage=$coverage abstained=$abstained " +
                "confidentIds=${confident.joinToString { "${it.first.id}:${it.second}" }}",
        )
        // Reported as the Arm A baseline: on disjoint-vocabulary synthetic fixtures the sparse
        // head abstains on part of the set and is not reliable enough alone; the veto stays in.
        assertThat(abstained).isGreaterThan(0)
        assertThat(confident.size + abstained).isEqualTo(fixtures.size)
    }

    @Test
    fun `a lyric known to the index classifies to its own theme`() {
        val guess = LyricSparseSpike.classify(byId("night_bus").text, fixtures)

        assertThat(guess.theme).isEqualTo("NIGHT_CITY")
        assertThat(guess.margin).isGreaterThan(0.0)
    }
}
