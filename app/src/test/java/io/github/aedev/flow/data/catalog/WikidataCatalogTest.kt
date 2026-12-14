package io.github.aedev.flow.data.catalog

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.Test

/**
 * ULTRA-051: Wikidata (CC0) is the first catalog source. The query shape and fixture
 * below were captured from the live SPARQL endpoint (The Dark Knight, tt0468569):
 * P345 IMDb id + P444 statement + P447 Rotten Tomatoes (Q105584) qualifier -> "94%".
 */
class WikidataCatalogTest {
    private val liveFixture =
        """
        {
          "head" : { "vars" : [ "item", "score" ] },
          "results" : {
            "bindings" : [ {
              "item" : { "type" : "uri", "value" : "http://www.wikidata.org/entity/Q163872" },
              "score" : { "type" : "literal", "value" : "94%" }
            } ]
          }
        }
        """.trimIndent()

    @Test
    fun `query filters by imdb id and rotten tomatoes qualifier`() {
        val query = WikidataCatalog.ratingsQuery("tt0468569")
        assertThat(query).contains("P345")
        assertThat(query).contains("Q105584")
        assertThat(query).contains("tt0468569")
    }

    @Test
    fun `parser reads qid and score from live-shaped fixture`() {
        val parsed = WikidataCatalog.parseRatings(liveFixture, "tt0468569")
        assertThat(parsed).isEqualTo(WikidataTitle("Q163872", "tt0468569", "94%"))
    }

    @Test
    fun `parser tolerates missing score and empty bindings`() {
        val noScore =
            """{"results":{"bindings":[{"item":{"type":"uri","value":"http://www.wikidata.org/entity/Q1"}}]}}"""
        assertThat(WikidataCatalog.parseRatings(noScore, "tt0000001"))
            .isEqualTo(WikidataTitle("Q1", "tt0000001", null))

        val empty = """{"results":{"bindings":[]}}"""
        assertThat(WikidataCatalog.parseRatings(empty, "tt0000001")).isNull()
        assertThat(WikidataCatalog.parseRatings("not json", "tt0000001")).isNull()
    }

    @Test
    fun `client fetches once and caches`() =
        runBlocking {
            var fetches = 0
            val catalog =
                WikidataCatalog(fetch = {
                    fetches++
                    liveFixture
                })
            val first = catalog.ratingsFor("tt0468569")
            val second = catalog.ratingsFor("tt0468569")
            assertThat(first).isEqualTo(WikidataTitle("Q163872", "tt0468569", "94%"))
            assertThat(second).isEqualTo(first)
            assertThat(fetches).isEqualTo(1)
        }

    @Test
    fun `invalid imdb ids never reach the network`() =
        runBlocking {
            var fetches = 0
            val catalog =
                WikidataCatalog(fetch = {
                    fetches++
                    liveFixture
                })
            assertThat(catalog.ratingsFor("""tt0468569"}. ?x <http://example> "y""")).isNull()
            assertThat(catalog.ratingsFor("not-an-id")).isNull()
            assertThat(catalog.ratingsFor("")).isNull()
            assertThat(fetches).isEqualTo(0)
        }

    @Test
    fun `endpoint url carries query and json format`() {
        val url = WikidataCatalog.endpointFor("SELECT ?x WHERE {}")
        assertThat(url).startsWith(WikidataCatalog.ENDPOINT)
        assertThat(url).contains("format=json")
        assertThat(url).contains("SELECT")
    }
}
