package io.github.aedev.flow.data.localmedia.covers

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Fork: one album MusicBrainz knows, offered as a cover for a song on the device. The pictures come
 * from the Cover Art Archive by the release group's id, so a group whose releases have no chosen
 * front image just shows its placeholder.
 */
data class CoverCandidate(
    val releaseGroupId: String,
    val title: String,
    val artist: String,
    val year: String = "",
    val type: String = "",
) {
    val thumbnailUrl: String get() = imageUrl(THUMBNAIL_PX)

    /** The group's front image at [sizePx], one of the archive's thumbnail sizes (250, 500 or 1200). */
    fun imageUrl(sizePx: Int): String = "$COVER_ART_ARCHIVE/release-group/$releaseGroupId/front-$sizePx"

    companion object {
        const val THUMBNAIL_PX = 250
        const val SAVED_PX = 1200
        const val FALLBACK_PX = 500
    }
}

/**
 * Lucene queries for MusicBrainz's search. Each field takes its words as a group, so a tag like
 * "Discovery (Remastered)" still finds "Discovery" and MusicBrainz ranks the closest first.
 */
object MusicBrainzQuery {
    fun releaseGroups(
        artist: String,
        album: String,
    ): String? = fields("releasegroup" to album, "artist" to artist)

    fun recordings(
        artist: String,
        title: String,
    ): String? = fields("recording" to title, "artist" to artist)

    /** Null when the main field (the first) has no words, since a search by artist alone isn't a cover. */
    private fun fields(vararg pairs: Pair<String, String>): String? {
        val groups = pairs.map { (field, text) -> field to words(text) }
        if (groups.first().second.isEmpty()) return null
        return groups
            .filter { it.second.isNotEmpty() }
            .joinToString(" AND ") { (field, words) -> "$field:(${words.joinToString(" ")})" }
    }

    /** The text's words with Lucene's operators and special characters escaped or dropped. */
    internal fun words(text: String): List<String> =
        text
            .split(Whitespace)
            .map { word -> word.map { if (it in SPECIAL) "\\$it" else it.toString() }.joinToString("") }
            .filter { it.isNotEmpty() && it.uppercase() !in OPERATORS && it.any(Char::isLetterOrDigit) }
            .take(MAX_WORDS)

    private val Whitespace = Regex("""\s+""")
    private const val SPECIAL = "+-&|!(){}[]^\"~*?:\\/"
    private val OPERATORS = setOf("AND", "OR", "NOT", "TO")
    private const val MAX_WORDS = 12
}

/** Reads MusicBrainz search responses into [CoverCandidate]s, most likely first and one per release group. */
object MusicBrainzResults {
    fun releaseGroups(body: String): List<CoverCandidate> {
        val parsed = runCatching { MbJson.decodeFromString<ReleaseGroupSearch>(body) }.getOrNull() ?: return emptyList()
        return parsed.groups
            .sortedByDescending { it.score }
            .map { group ->
                CoverCandidate(
                    releaseGroupId = group.id,
                    title = group.title,
                    artist = group.credits.credited(),
                    year = group.date.year(),
                    type = group.type.orEmpty(),
                )
            }.unique()
    }

    fun recordings(body: String): List<CoverCandidate> {
        val parsed = runCatching { MbJson.decodeFromString<RecordingSearch>(body) }.getOrNull() ?: return emptyList()
        return parsed.recordings
            .sortedByDescending { it.score }
            .flatMap { recording ->
                // Official albums first, so a song's own album shows before the compilations it is on.
                recording.releases
                    .sortedBy { release -> (if (release.status == "Official") 0 else 2) + (if (release.group?.type == "Album") 0 else 1) }
                    .mapNotNull { release ->
                        val group = release.group ?: return@mapNotNull null
                        CoverCandidate(
                            releaseGroupId = group.id,
                            title = group.title?.takeIf(String::isNotBlank) ?: release.title,
                            artist = recording.credits.credited(),
                            year = release.date.year(),
                            type = group.type.orEmpty(),
                        )
                    }
            }.unique()
    }

    /** One per release group, only ids that are MusicBrainz ids, since they go into a URL. */
    internal fun List<CoverCandidate>.unique(): List<CoverCandidate> =
        filter { MbId.matches(it.releaseGroupId) && it.title.isNotBlank() }
            .distinctBy { it.releaseGroupId }
            .take(MAX_RESULTS)

    private fun List<Credit>.credited(): String = joinToString("") { it.name + it.joinphrase }.trim()

    private fun String?.year(): String = this?.take(YEAR_LENGTH)?.takeIf { it.length == YEAR_LENGTH && it.all(Char::isDigit) }.orEmpty()

    private val MbId = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
    private const val YEAR_LENGTH = 4
    internal const val MAX_RESULTS = 12

    private val MbJson =
        Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            isLenient = true
        }

    @Serializable
    private data class ReleaseGroupSearch(
        @SerialName("release-groups") val groups: List<ReleaseGroup> = emptyList(),
    )

    @Serializable
    private data class ReleaseGroup(
        val id: String = "",
        val title: String = "",
        val score: Int = 0,
        @SerialName("primary-type") val type: String? = null,
        @SerialName("first-release-date") val date: String? = null,
        @SerialName("artist-credit") val credits: List<Credit> = emptyList(),
    )

    @Serializable
    private data class Credit(
        val name: String = "",
        val joinphrase: String = "",
    )

    @Serializable
    private data class RecordingSearch(
        val recordings: List<Recording> = emptyList(),
    )

    @Serializable
    private data class Recording(
        val score: Int = 0,
        @SerialName("artist-credit") val credits: List<Credit> = emptyList(),
        val releases: List<Release> = emptyList(),
    )

    @Serializable
    private data class Release(
        val title: String = "",
        val date: String? = null,
        val status: String? = null,
        @SerialName("release-group") val group: Group? = null,
    )

    @Serializable
    private data class Group(
        val id: String = "",
        val title: String? = null,
        @SerialName("primary-type") val type: String? = null,
    )
}

private const val COVER_ART_ARCHIVE = "https://coverartarchive.org"
