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
import java.util.LinkedHashMap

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
    private val maxCacheEntries: Int = MAX_CACHE_ENTRIES,
) {
    init {
        require(maxCacheEntries > 0) { "maxCacheEntries must be > 0" }
    }

    // Wrapper lets a successful miss be cached while a failed fetch is not (so it can retry).
    private data class CachedTitle(
        val title: WikidataTitle?,
    )

    private val cacheLock = Any()

    // Access-order LRU: evict the least recently used resolved/negative entry, never clear
    // every cached title just because the next lookup happens to be new.
    private val cache =
        object : LinkedHashMap<String, CachedTitle>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedTitle>?): Boolean = size > maxCacheEntries
        }

    private fun cached(imdbId: String): CachedTitle? = synchronized(cacheLock) { cache[imdbId] }

    private fun cacheTitle(
        imdbId: String,
        title: WikidataTitle?,
    ) {
        synchronized(cacheLock) { cache[imdbId] = CachedTitle(title) }
    }

    suspend fun ratingsFor(imdbId: String): WikidataTitle? {
        if (!IMDB_ID.matches(imdbId)) return null
        cached(imdbId)?.let { return it.title }
        val json =
            try {
                withContext(Dispatchers.IO) { fetch(endpointFor(ratingsQuery(imdbId))) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            } ?: return null
        val parsed = parseRatings(json, imdbId)
        cacheTitle(imdbId, parsed)
        return parsed
    }

    companion object {
        const val ENDPOINT = "https://query.wikidata.org/bigdata/namespace/wdq/sparql"
        const val USER_AGENT = "FlowUltra/1.0 (https://github.com/Xenoslyce/flow)"

        const val MAX_CACHE_ENTRIES = 4_096

        private val IMDB_ID = Regex("""tt\d{7,8}""")
        private val QID = Regex("""^Q[1-9][0-9]*$""")
        private val SCORE = Regex("""^([0-9]{1,3})%?$""")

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
            LIMIT 20
            """.trimIndent()

        /** Normalizes a recorded percentage to `N%`; invalid/out-of-range values are unknown (null). */
        internal fun normalizeScore(raw: String?): String? {
            if (raw == null) return null
            val compact = raw.filterNot { it.isWhitespace() }
            if (compact.isEmpty()) return null
            val match = SCORE.matchEntire(compact) ?: return null
            val value = match.groupValues[1].toIntOrNull() ?: return null
            if (value !in 0..100) return null
            return "$value%"
        }

        fun endpointFor(query: String): String = "$ENDPOINT?query=${URLEncoder.encode(query, "UTF-8")}&format=json"

        fun parseRatings(
            json: String,
            imdbId: String,
        ): WikidataTitle? {
            // Malformed shapes at any nesting level mean "no usable row", never a throw.
            val bindings =
                runCatching {
                    Json
                        .parseToJsonElement(json)
                        .jsonObject["results"]
                        ?.jsonObject
                        ?.get("bindings")
                        ?.jsonArray
                }.getOrNull() ?: return null
            var best: WikidataTitle? = null
            var bestScore = -1
            for (element in bindings) {
                val row = runCatching { element.jsonObject }.getOrNull() ?: continue
                val itemUri =
                    runCatching {
                        row["item"]
                            ?.jsonObject
                            ?.get("value")
                            ?.jsonPrimitive
                            ?.contentOrNull
                    }.getOrNull() ?: continue
                val qid = itemUri.substringAfterLast('/')
                if (!QID.matches(qid)) continue
                val rawScore =
                    runCatching {
                        row["score"]
                            ?.jsonObject
                            ?.get("value")
                            ?.jsonPrimitive
                            ?.contentOrNull
                    }.getOrNull()
                val score = normalizeScore(rawScore)
                val scoreValue = score?.removeSuffix("%")?.toIntOrNull() ?: -1
                // Prefer a valid scored row over an unscored one, highest score then lowest QID
                // for deterministic output independent of SPARQL binding order.
                val current = best
                if (current == null || scoreValue > bestScore || (scoreValue == bestScore && qid < current.qid)) {
                    best = WikidataTitle(qid = qid, imdbId = imdbId, rottenTomatoesScore = score)
                    bestScore = scoreValue
                }
            }
            return best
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
