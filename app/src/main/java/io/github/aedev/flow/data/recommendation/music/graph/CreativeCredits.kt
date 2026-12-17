package io.github.aedev.flow.data.recommendation.music.graph

import io.github.aedev.flow.data.local.dao.CreativeAssertionDetail
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import javax.inject.Inject
import javax.inject.Singleton

/** One MusicBrainz recording search candidate; the listener chooses which recording is theirs. */
data class RecordingCandidate(
    val mbid: String,
    val title: String,
    val artist: String,
    val score: Int,
)

enum class CreativeDirection { SAMPLES, SAMPLED_BY }

/** One direct SAMPLE_OF claim with its active assertions/citations in both directions. */
data class CreativeCreditClaim(
    val edgeId: String,
    val kind: String,
    val direction: CreativeDirection,
    val otherId: String,
    val otherLabel: String,
    val supporters: Int,
    val disputed: Boolean,
    val assertions: List<CreativeAssertionDetail>,
)

data class CreativeCreditsResult(
    val claims: List<CreativeCreditClaim>,
    val truncated: Boolean,
)

/** Parses MusicBrainz recording search results without trusting ranks or non-MBID ids. */
object MusicBrainzRecordingSearchParser {
    private const val MAX_RESULTS = 8
    private val MBID = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

    fun parse(body: String): List<RecordingCandidate> {
        val root = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return emptyList()
        val recordings =
            root["recordings"]?.let { runCatching { it.jsonArray }.getOrNull() } ?: return emptyList()
        val out = ArrayList<RecordingCandidate>()
        for (element in recordings) {
            val recording = runCatching { element.jsonObject }.getOrNull() ?: continue
            val id = recording.string("id")?.lowercase()?.takeIf { MBID.matches(it) } ?: continue
            val title = recording.string("title")?.trim().orEmpty()
            if (title.isBlank()) continue
            val artist =
                recording["artist-credit"]
                    ?.let { runCatching { it.jsonArray }.getOrNull() }
                    ?.mapNotNull { credit ->
                        val obj = runCatching { credit.jsonObject }.getOrNull() ?: return@mapNotNull null
                        val name = obj.string("name") ?: return@mapNotNull null
                        name + (obj.string("joinphrase") ?: "")
                    }?.joinToString("")
                    ?.trim()
                    .orEmpty()
            val score = recording["score"]?.let { runCatching { it.jsonPrimitive.intOrNull }.getOrNull() } ?: 0
            out += RecordingCandidate(id, title, artist, score)
        }
        return out
            .sortedWith(compareByDescending<RecordingCandidate> { it.score }.thenBy { it.title.lowercase() }.thenBy { it.mbid })
            .distinctBy { it.mbid }
            .take(MAX_RESULTS)
    }

    private fun kotlinx.serialization.json.JsonObject.string(key: String): String? =
        this[key]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
}

/** On-demand MusicBrainz credits lookup + ingest; user-triggered, rate-limited by the shared client. */
@Singleton
class CreativeCreditsRepository
    @Inject
    constructor(
        private val client: MusicBrainzClient,
        private val store: CreativeGraphStore,
        private val ingest: CreativeGraphIngest,
    ) {
        suspend fun search(
            artist: String,
            title: String,
        ): Result<List<RecordingCandidate>> =
            resultOf {
                require(artist.isNotBlank() && title.isNotBlank()) { "artist and title are required" }
                MusicBrainzRecordingSearchParser.parse(client.searchRecordings(artist, title))
            }

        suspend fun claimsFor(recordingMbid: String): CreativeCreditsResult = store.creditClaims(recordingMbid)

        suspend fun ingestAndLoad(recordingMbid: String): Result<CreativeCreditsResult> =
            resultOf {
                ingest.ingestRecording(recordingMbid).getOrThrow()
                store.creditClaims(recordingMbid)
            }

        private inline fun <T> resultOf(block: () -> T): Result<T> =
            try {
                Result.success(block())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
    }
