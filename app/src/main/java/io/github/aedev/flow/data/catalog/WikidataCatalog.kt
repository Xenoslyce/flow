package io.github.aedev.flow.data.catalog

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/** One catalog title resolved through Wikidata (CC0 structured data, ULTRA-051). */
data class WikidataTitle(
    val qid: String,
    val imdbId: String,
    /** Rotten Tomatoes critic score as recorded (e.g. "94%"); null when unrecorded. */
    val rottenTomatoesScore: String? = null,
)

/**
 * Minimal Wikidata SPARQL client for film/TV metadata (ULTRA-051, blueprint Ch03).
 *
 * Wikidata structured data is CC0, so resolved metadata may be cached and derived from
 * freely — unlike TMDB (attribution + 6-month cache cap) or AniList (no storage as
 * backup). The anonymous endpoint asks for an identifying User-Agent and allows roughly
 * 240 requests/minute; results are cached in memory per IMDb id. The endpoint is
 * migrating to query-next.wikidata.org (access to both until June 2027 per Wikimedia);
 * [ENDPOINT] is the single place to swap.
 *
 * The query shape was verified live against the endpoint: P345 (IMDb id) + P444 review
 * score statement + P447 (reviewed by) qualifier Rotten Tomatoes (Q105584).
 */
class WikidataCatalog(
    private val http: OkHttpClient = OkHttpClient(),
    private val fetch: suspend (url: String) -> String? = { url -> defaultFetch(http, url) },
) {
    // ConcurrentHashMap forbids null values, so the cache stores a wrapper: a successful
    // lookup with no match is cached as a negative hit, while a failed fetch is not cached
    // (so a transient outage can be retried).
    private data class CachedTitle(
        val title: WikidataTitle?,
    )

    private val cache = ConcurrentHashMap<String, CachedTitle>()

    suspend fun ratingsFor(imdbId: String): WikidataTitle? {
        if (!IMDB_ID.matches(imdbId)) return null
        cache[imdbId]?.let { return it.title }
        val json =
            try {
                withContext(Dispatchers.IO) { fetch(endpointFor(ratingsQuery(imdbId))) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            } ?: return null
        val parsed = parseRatings(json, imdbId)
        // Bound the cache; a clear is rare (thousands of distinct titles in one session).
        if (cache.size >= MAX_CACHE_ENTRIES && !cache.containsKey(imdbId)) cache.clear()
        cache[imdbId] = CachedTitle(parsed)
        return parsed
    }

    companion object {
        const val ENDPOINT = "https://query.wikidata.org/bigdata/namespace/wdq/sparql"
        const val USER_AGENT = "FlowUltra/1.0 (https://github.com/Xenoslyce/flow)"

        const val MAX_CACHE_ENTRIES = 4_096

        private val IMDB_ID = Regex("""tt\d{7,8}""")

        internal fun ratingsQuery(imdbId: String): String =
            """
            SELECT ?item ?score WHERE {
              ?item <http://www.wikidata.org/prop/direct/P345> "$imdbId".
              OPTIONAL {
                ?item <http://www.wikidata.org/prop/P444> ?st.
                ?st <http://www.wikidata.org/prop/statement/P444> ?score.
                ?st <http://www.wikidata.org/prop/qualifier/P447> <http://www.wikidata.org/entity/Q105584>.
              }
            }
            LIMIT 1
            """.trimIndent()

        fun endpointFor(query: String): String = "$ENDPOINT?query=${URLEncoder.encode(query, "UTF-8")}&format=json"

        fun parseRatings(
            json: String,
            imdbId: String,
        ): WikidataTitle? {
            // Malformed shapes at any nesting level mean "no usable row", never a throw.
            val first =
                runCatching {
                    val root = Json.parseToJsonElement(json).jsonObject
                    root["results"]
                        ?.jsonObject
                        ?.get("bindings")
                        ?.jsonArray
                        ?.firstOrNull()
                        ?.jsonObject
                }.getOrNull() ?: return null
            val itemUri =
                runCatching {
                    first["item"]
                        ?.jsonObject
                        ?.get("value")
                        ?.jsonPrimitive
                        ?.contentOrNull
                }.getOrNull() ?: return null
            val qid = itemUri.substringAfterLast('/')
            if (qid.isBlank()) return null
            val score =
                runCatching {
                    first["score"]
                        ?.jsonObject
                        ?.get("value")
                        ?.jsonPrimitive
                        ?.contentOrNull
                }.getOrNull()
            return WikidataTitle(qid = qid, imdbId = imdbId, rottenTomatoesScore = score)
        }

        private fun defaultFetch(
            http: OkHttpClient,
            url: String,
        ): String? {
            val request =
                Request
                    .Builder()
                    .url(url)
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "application/sparql-results+json")
                    .get()
                    .build()
            return http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                response.body?.string()
            }
        }
    }
}
