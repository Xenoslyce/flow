package io.github.aedev.flow.data.catalog

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.Test

/** Fixture-backed metadata quality checks for the CC0 Wikidata catalog client (ULTRA-051). */
class WikidataCatalogQualityTest {
    private fun fixture(name: String): String =
        checkNotNull(javaClass.classLoader?.getResourceAsStream("catalog/$name")) {
            "missing catalog fixture $name"
        }.bufferedReader().use { it.readText() }

    @Test
    fun `multi-binding fixture prefers a scored row over an unscored row`() {
        val parsed = WikidataCatalog.parseRatings(fixture("wikidata-multi-bindings.json"), "tt0468569")

        assertThat(parsed).isEqualTo(WikidataTitle("Q42", "tt0468569", "94%"))
    }

    @Test
    fun `invalid or out of range scores become unknown and valid score wins`() {
        val parsed = WikidataCatalog.parseRatings(fixture("wikidata-mixed-quality.json"), "tt0468569")

        assertThat(parsed).isEqualTo(WikidataTitle("Q11", "tt0468569", "87%"))
        assertThat(WikidataCatalog.normalizeScore("150%")).isNull()
        assertThat(WikidataCatalog.normalizeScore("-5%")).isNull()
        assertThat(WikidataCatalog.normalizeScore("n/a")).isNull()
        assertThat(WikidataCatalog.normalizeScore("")).isNull()
        assertThat(WikidataCatalog.normalizeScore("0%")).isEqualTo("0%")
        assertThat(WikidataCatalog.normalizeScore("100")).isEqualTo("100%")
        assertThat(WikidataCatalog.normalizeScore(" 87 % ")).isEqualTo("87%")
    }

    @Test
    fun `competing scored bindings choose highest numeric score deterministically`() {
        val parsed = WikidataCatalog.parseRatings(fixture("wikidata-competing-scores.json"), "tt0468569")

        assertThat(parsed).isEqualTo(WikidataTitle("Q21", "tt0468569", "90%"))
    }

    @Test
    fun `malformed qids are rejected while valid rows survive`() {
        assertThat(WikidataCatalog.parseRatings(fixture("wikidata-no-valid-qid.json"), "tt0468569")).isNull()
        val mixed =
            """
            {"results":{"bindings":[
              {"item":{"value":"http://www.wikidata.org/entity/notqid"},"score":{"value":"90%"}},
              {"item":{"value":"http://www.wikidata.org/entity/Q7"},"score":{"value":"bad"}}
            ]}}
            """.trimIndent()
        assertThat(WikidataCatalog.parseRatings(mixed, "tt0468569"))
            .isEqualTo(WikidataTitle("Q7", "tt0468569", null))
    }

    @Test
    fun `bounded cache evicts only least recently used entry instead of clearing all`() =
        runBlocking {
            val fetches = mutableMapOf<String, Int>()
            val catalog =
                WikidataCatalog(
                    maxCacheEntries = 2,
                    fetch = { url ->
                        val id = Regex("""tt\d{7,8}""").find(url)?.value
                        if (id != null) fetches[id] = (fetches[id] ?: 0) + 1
                        if (id == "tt0000003") {
                            """{"results":{"bindings":[{"item":{"value":"http://www.wikidata.org/entity/Q3"},"score":{"value":"93%"}}]}}"""
                        } else if (id == "tt0000002") {
                            """{"results":{"bindings":[]}}"""
                        } else {
                            """{"results":{"bindings":[{"item":{"value":"http://www.wikidata.org/entity/Q1"},"score":{"value":"91%"}}]}}"""
                        }
                    },
                )
            assertThat(catalog.ratingsFor("tt0000001")?.qid).isEqualTo("Q1")
            assertThat(catalog.ratingsFor("tt0000002")).isNull() // negative hit cached
            assertThat(catalog.ratingsFor("tt0000001")?.qid).isEqualTo("Q1") // refresh LRU order
            assertThat(catalog.ratingsFor("tt0000003")?.qid).isEqualTo("Q3") // evicts tt0000002
            assertThat(catalog.ratingsFor("tt0000001")?.qid).isEqualTo("Q1") // still cached
            assertThat(catalog.ratingsFor("tt0000002")).isNull() // refetched after eviction
            assertThat(fetches["tt0000001"]).isEqualTo(1)
            assertThat(fetches["tt0000002"]).isEqualTo(2)
            assertThat(fetches["tt0000003"]).isEqualTo(1)
        }

    @Test
    fun `transient fetch failure is not cached and retries`() =
        runBlocking {
            var calls = 0
            val catalog =
                WikidataCatalog(
                    fetch = {
                        calls++
                        if (calls == 1) {
                            null
                        } else {
                            """{"results":{"bindings":[{"item":{"value":"http://www.wikidata.org/entity/Q5"},"score":{"value":"88%"}}]}}"""
                        }
                    },
                )
            assertThat(catalog.ratingsFor("tt0000005")).isNull()
            assertThat(catalog.ratingsFor("tt0000005")).isEqualTo(WikidataTitle("Q5", "tt0000005", "88%"))
            assertThat(calls).isEqualTo(2)
        }
}
