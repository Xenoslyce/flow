package io.github.aedev.flow.data.recommendation.music.graph

import io.github.aedev.flow.data.local.dao.CreativeAssertionDetail
import io.github.aedev.flow.data.lyrics.LyricsMatching
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** One MusicBrainz recording search candidate; the listener chooses which recording is theirs. */
data class RecordingCandidate(
    val mbid: String,
    val title: String,
    val artist: String,
    val score: Int,
    /** Fork: what tells one recording of a song from another: its note, length and first release (" · "). */
    val detail: String = "",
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
            out += RecordingCandidate(id, title, artist, score, detail(recording))
        }
        return out
            .sortedWith(compareByDescending<RecordingCandidate> { it.score }.thenBy { it.title.lowercase() }.thenBy { it.mbid })
            .distinctBy { it.mbid }
            .take(MAX_RESULTS)
    }

    /** A song has many recordings (album, single, live, remaster) that read alike by title and artist alone. */
    private fun detail(recording: kotlinx.serialization.json.JsonObject): String {
        val note = recording.string("disambiguation")?.trim()?.takeIf { it.isNotEmpty() }
        val length =
            recording["length"]?.let { runCatching { it.jsonPrimitive.intOrNull }.getOrNull() }?.takeIf { it > 0 }?.let { ms ->
                val seconds = ms / 1_000
                "%d:%02d".format(Locale.ROOT, seconds / 60, seconds % 60)
            }
        val release =
            recording["releases"]
                ?.let { runCatching { it.jsonArray }.getOrNull() }
                ?.firstNotNullOfOrNull {
                    runCatching { it.jsonObject }
                        .getOrNull()
                        ?.string("title")
                        ?.trim()
                        ?.takeIf(String::isNotEmpty)
                }
        val year = recording.string("first-release-date")?.take(4)?.takeIf { it.length == 4 && it.all(Char::isDigit) }
        return listOfNotNull(note, length, release, year).joinToString(" · ")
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
                // Fork: a YouTube upload's "(Official Video)", "feat. X", " - Topic" or "VEVO" would match no recording.
                val song = LyricsMatching.cleanTitle(title)
                val credit =
                    LyricsMatching
                        .cleanArtist(artist)
                        .removeSuffix("VEVO")
                        .trim()
                        .ifBlank { artist.trim() }
                MusicBrainzRecordingSearchParser.parse(client.searchRecordings(credit, song))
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
