package io.github.aedev.flow.data.recommendation.music.graph

import io.github.aedev.flow.data.localmedia.covers.MusicBrainzQuery
import io.github.aedev.flow.di.MetadataClient
import io.github.aedev.flow.utils.PerformanceDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

data class CreativeImportClaim(
    val fromMbid: String,
    val fromTitle: String?,
    val toMbid: String,
    val toTitle: String?,
    val relationId: String,
    val citationUrl: String,
    val observedAtMs: Long,
)

/** Parses MusicBrainz recording relationships into normalized directed SAMPLE_OF claims. */
object MusicBrainzRelationsParser {
    const val SAMPLE_RELATION_TYPE_ID = "9efd9ce9-e702-448b-8e76-641515e8fe62"

    fun parseSampleClaims(
        recordingMbid: String,
        responseJson: String,
        observedAtMs: Long,
    ): List<CreativeImportClaim> {
        val root = runCatching { Json.parseToJsonElement(responseJson).jsonObject }.getOrNull() ?: return emptyList()
        val subjectTitle = root.string("title")
        val relations = root["relations"]?.let { runCatching { it.jsonArray }.getOrNull() } ?: return emptyList()
        val claims = ArrayList<CreativeImportClaim>()
        for (element in relations) {
            val relation = runCatching { element.jsonObject }.getOrNull() ?: continue
            val typeId = relation.string("type-id") ?: relation.string("typeID")
            if (typeId != SAMPLE_RELATION_TYPE_ID) continue
            val relationId = relation.string("id")?.takeIf { it.isNotBlank() } ?: continue
            val related = relation["recording"]?.let { runCatching { it.jsonObject }.getOrNull() } ?: continue
            val relatedId = related.string("id")?.takeIf { it.isNotBlank() } ?: continue
            if (relatedId.equals(recordingMbid, ignoreCase = true)) continue
            val relatedTitle = related.string("title")
            val backward = relation.string("direction").equals("backward", ignoreCase = true)
            val from = if (backward) relatedId else recordingMbid
            val to = if (backward) recordingMbid else relatedId
            val fromTitle = if (backward) relatedTitle else subjectTitle
            val toTitle = if (backward) subjectTitle else relatedTitle
            claims +=
                CreativeImportClaim(
                    fromMbid = from,
                    fromTitle = fromTitle,
                    toMbid = to,
                    toTitle = toTitle,
                    relationId = relationId,
                    citationUrl = "https://musicbrainz.org/recording/$recordingMbid#relations",
                    observedAtMs = observedAtMs,
                )
        }
        return claims.distinctBy { Triple(it.relationId, it.fromMbid, it.toMbid) }
    }

    /** Whether [responseJson] is [recordingMbid]'s own answer with its relationship list, so a missing claim means removed. */
    fun answered(
        recordingMbid: String,
        responseJson: String,
    ): Boolean {
        val root = runCatching { Json.parseToJsonElement(responseJson).jsonObject }.getOrNull() ?: return false
        val id = root.string("id")
        return (id == null || id.equals(recordingMbid, ignoreCase = true)) &&
            root["relations"]?.let { runCatching { it.jsonArray }.isSuccess } == true
    }

    private fun JsonObject.string(key: String): String? = this[key]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
}

/**
 * Rate-limited MusicBrainz WS/2 client: one shared limiter at one request per second, single
 * flight through the mutex, meaningful User-Agent, failures surface as Result from the ingest.
 */
@Singleton
class MusicBrainzClient internal constructor(
    private val fetch: suspend (String) -> String,
    private val now: () -> Long,
    private val sleep: suspend (Long) -> Unit,
) {
    @Inject
    constructor(
        @MetadataClient client: OkHttpClient,
    ) : this(
        fetch = { url ->
            withContext(PerformanceDispatcher.networkIO) {
                // Fork: a 503 is MusicBrainz busy or slowing this phone down, so wait a moment and ask once more.
                fetchOnce(client, url) ?: run {
                    delay(BUSY_RETRY_MS)
                    fetchOnce(client, url) ?: throw MusicBrainzHttpException(HTTP_BUSY)
                }
            }
        },
        now = { System.currentTimeMillis() },
        sleep = { delay(it) },
    )

    private val rateLock = Mutex()
    private var lastRequestAt: Long? = null

    suspend fun recordingRelations(recordingMbid: String): String {
        require(MBID.matches(recordingMbid)) { "invalid MusicBrainz recording id" }
        return paced("https://musicbrainz.org/ws/2/recording/$recordingMbid?inc=recording-rels+work-rels&fmt=json")
    }

    /** Searches recordings by title + artist for manual selection; never auto-selects a candidate. */
    suspend fun searchRecordings(
        artist: String,
        title: String,
    ): String {
        val query = MusicBrainzQuery.recordings(artist, title) ?: return """{"recordings":[]}"""
        val url =
            "https://musicbrainz.org/ws/2/recording"
                .toHttpUrl()
                .newBuilder()
                .addQueryParameter("query", query)
                .addQueryParameter("fmt", "json")
                .addQueryParameter("limit", SEARCH_LIMIT.toString())
                .build()
                .toString()
        return paced(url)
    }

    private suspend fun paced(url: String): String =
        rateLock.withLock {
            val last = lastRequestAt
            if (last != null) {
                val wait = last + MIN_INTERVAL_MS - now()
                if (wait > 0L) sleep(wait)
            }
            try {
                fetch(url)
            } finally {
                lastRequestAt = now()
            }
        }

    companion object {
        const val MIN_INTERVAL_MS = 1_000L
        const val SEARCH_LIMIT = 8
        const val USER_AGENT = "FlowUltra/1.0 (https://github.com/Xenoslyce/flow)"
        private val MBID = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
        const val HTTP_BUSY = 503
        private const val BUSY_RETRY_MS = 2_000L

        /** One request: the body, or null on a 503 so the caller can wait and retry; any other failure throws. */
        private fun fetchOnce(
            client: OkHttpClient,
            url: String,
        ): String? {
            val request =
                Request
                    .Builder()
                    .url(url)
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "application/json")
                    .build()
            return client.newCall(request).execute().use { response ->
                when {
                    response.code == HTTP_BUSY -> null
                    !response.isSuccessful -> throw MusicBrainzHttpException(response.code)
                    else -> response.body?.string() ?: throw IOException("empty MusicBrainz response")
                }
            }
        }
    }
}

/** Fork: MusicBrainz answered with HTTP [code] instead of a result, so the app can say which. */
class MusicBrainzHttpException(
    val code: Int,
) : IOException("MusicBrainz HTTP $code")

data class CreativeIngestSummary(
    val claims: Int,
)

/** Ingests MusicBrainz recording sample relationships into the provenance store idempotently. */
@Singleton
class CreativeGraphIngest internal constructor(
    private val client: MusicBrainzClient,
    private val store: CreativeGraphStore,
    private val clock: () -> Long,
) {
    @Inject
    constructor(
        client: MusicBrainzClient,
        store: CreativeGraphStore,
    ) : this(client, store, { System.currentTimeMillis() })

    suspend fun ingestRecording(recordingMbid: String): Result<CreativeIngestSummary> =
        runCatching {
            val json = client.recordingRelations(recordingMbid)
            val now = clock()
            val claims = MusicBrainzRelationsParser.parseSampleClaims(recordingMbid, json, now)
            for (claim in claims) {
                val fromRef = store.upsertRef("musicbrainz", claim.fromMbid, claim.fromTitle ?: claim.fromMbid)
                val toRef = store.upsertRef("musicbrainz", claim.toMbid, claim.toTitle ?: claim.toMbid)
                val edgeId = store.upsertEdge("SAMPLE_OF", fromRef, toRef)
                val originId = store.upsertOrigin("musicbrainz", claim.relationId)
                val assertionId =
                    store.observeAssertion(
                        edgeId = edgeId,
                        originId = originId,
                        stance = "SUPPORT",
                        upstreamId = claim.relationId,
                        revision = "mb-rel-${claim.relationId}",
                        observedAtMs = now,
                    )
                store.addCitationIfAbsent(
                    assertionId = assertionId,
                    citationKey = "mb-${claim.relationId}",
                    url = claim.citationUrl,
                    label = "MusicBrainz recording relationship",
                    observedAtMs = now,
                )
            }
            if (MusicBrainzRelationsParser.answered(recordingMbid, json)) withdrawUnseen("musicbrainz:$recordingMbid", now)
            CreativeIngestSummary(claims.size)
        }

    /**
     * Fork: a MusicBrainz credit on [root] that this fresh answer no longer carries was removed or
     * corrected there (a flipped direction comes back as a new edge), so it stops showing.
     */
    private suspend fun withdrawUnseen(
        root: String,
        now: Long,
    ) {
        for (reverse in listOf(false, true)) {
            for (row in store.neighbors(root, reverse).rows) {
                store
                    .activeAssertions(row.edgeId)
                    .filter { it.provider == "musicbrainz" && it.observedAtMs < now }
                    .distinctBy { it.assertionId }
                    .forEach { store.withdraw(it.assertionId, now) }
            }
        }
    }
}
