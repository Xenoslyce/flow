package io.github.aedev.flow.data.music.sources

import io.github.aedev.flow.data.music.identity.SongIdentity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/**
 * What Flow reads from SoundCloud's web API (`api-v2.soundcloud.com`), the one the website itself
 * uses: the public client id inside the site's scripts, songs, and the stream a song plays from.
 * Pure, so the tests read the same shapes the app does.
 */
internal object SoundCloudJson {
    private val json = Json { ignoreUnknownKeys = true }
    private val SCRIPT = Regex("""<script[^>]+src="(https://[a-z0-9-]+\.sndcdn\.com/[^"]+\.js)"""")
    private val CLIENT_ID = Regex("""client_id\s*[:=]\s*"?([A-Za-z0-9_-]{32})(?![A-Za-z0-9_-])""")
    private val PAGE_CLIENT_ID = Regex(""""clientId"\s*:\s*"([A-Za-z0-9_-]{32})"""")

    /** The site's script addresses, last first: the client id sits in one of the last. */
    fun scriptUrls(html: String): List<String> =
        SCRIPT
            .findAll(html)
            .map { it.groupValues[1] }
            .toList()
            .asReversed()

    fun clientIdIn(script: String): String? = CLIENT_ID.find(script)?.groupValues?.get(1)

    /**
     * The client id a page carries itself: the phone site (`m.soundcloud.com`) puts it in the page's
     * own data as `"clientId"`, and some desktop pages name it inline too.
     */
    fun clientIdInPage(html: String): String? = PAGE_CLIENT_ID.find(html)?.groupValues?.get(1) ?: clientIdIn(html)

    /** The playable songs of a search page or a single track: blocked and preview-only songs left out. */
    fun songs(body: String): List<SourceSong> {
        val root = parse(body) ?: return emptyList()
        val items = (root as? JsonObject)?.get("collection") as? JsonArray ?: JsonArray(listOf(root))
        return items.mapNotNull { (it as? JsonObject)?.let(::song) }
    }

    /**
     * The playable songs of a charts page: each row holds its song under `track`, as NewPipe's
     * charts extractor reads it. Rows without one are skipped.
     */
    fun chartSongs(body: String): List<SourceSong> {
        val rows = (parse(body) as? JsonObject)?.get("collection") as? JsonArray ?: return emptyList()
        return rows.mapNotNull { row -> (row as? JsonObject)?.obj("track")?.let(::song) }
    }

    /** A track object as one song; null for anything else, or a song that cannot play in full. */
    fun song(track: JsonObject): SourceSong? {
        if (track.string("kind") != null && track.string("kind") != "track") return null
        val id = track.long("id") ?: return null
        if (track.bool("streamable") == false) return null
        if (track.string("policy") in UNPLAYABLE_POLICIES) return null
        val title =
            track
                .string("title")
                ?.trim()
                .orEmpty()
                .ifEmpty { return null }
        val user = track.obj("user")
        val publisher = track.obj("publisher_metadata")
        val credited = publisher?.string("artist")?.takeIf(String::isNotBlank)
        val uploader = user?.string("username").orEmpty()
        // A label's or a fan's upload with no credit names the artist in its title: "Artist - Song".
        val (artist, song) = credited?.let { it to title } ?: SongIdentity.titleCredit(title, uploader) ?: (uploader to title)
        val artwork = (track.string("artwork_url") ?: user?.string("avatar_url")).orEmpty().replace("-large.", "-t500x500.")
        val durationMs = track.long("full_duration") ?: track.long("duration") ?: 0L
        val year = (track.string("release_date") ?: track.string("created_at"))?.take(4)?.toIntOrNull()
        return SourceSong(
            id = ExternalMusicIds.soundCloud(id),
            title = song,
            artist = artist,
            artworkUrl = artwork,
            durationSeconds = (durationMs / MS_PER_SECOND).toInt(),
            pageUrl = track.string("permalink_url").orEmpty(),
            album = publisher?.string("album_title").orEmpty(),
            year = year,
            plays = track.long("playback_count") ?: 0L,
            likes = track.long("likes_count") ?: track.long("favoritings_count") ?: 0L,
            tags = listOfNotNull(track.string("genre"), track.string("tag_list")).joinToString(" ").trim(),
        )
    }

    /** Which of a track's transcodings to play, and the authorization its stream address asks for. */
    data class Pick(
        val transcodingUrl: String,
        val isHls: Boolean,
        val trackAuthorization: String?,
    )

    /**
     * The best full transcoding of a track: AAC over HLS, then SoundCloud's adaptive AAC playlist,
     * then MP3 over HLS. The player opens every SoundCloud song as HLS, so plain files are passed
     * over (SoundCloud has retired them), as are encrypted streams, previews and Opus.
     */
    fun pick(trackBody: String): Pick? {
        val track = parse(trackBody) as? JsonObject ?: return null
        val transcodings = track.obj("media")?.get("transcodings") as? JsonArray ?: return null
        val best =
            transcodings
                .mapNotNull { it as? JsonObject }
                .filter { it.bool("snipped") != true && it.string("url") != null }
                .mapNotNull { coding ->
                    val format = coding.obj("format")
                    val protocol = format?.string("protocol")
                    val mime = format?.string("mime_type").orEmpty()
                    val rank =
                        when {
                            protocol == "hls" && ("mp4a" in mime || "mp4" in mime) -> 0
                            protocol == "hls" && "mpegurl" in mime -> 1
                            protocol == "hls" && "mpeg" in mime -> 2
                            else -> null
                        }
                    rank?.let { it to coding }
                }.minByOrNull { it.first }
                ?: return null
        return Pick(
            transcodingUrl = best.second.string("url")!!,
            isHls = true,
            trackAuthorization = track.string("track_authorization"),
        )
    }

    /** The stream address a transcoding request answers with. */
    fun streamUrl(body: String): String? = (parse(body) as? JsonObject)?.string("url")?.takeIf { it.startsWith("https://") }

    private fun parse(body: String): JsonElement? = runCatching { json.parseToJsonElement(body) }.getOrNull()

    private val UNPLAYABLE_POLICIES = setOf("BLOCK", "SNIP")
    private const val MS_PER_SECOND = 1000L
}

internal fun JsonObject.obj(key: String): JsonObject? = get(key) as? JsonObject

internal fun JsonObject.string(key: String): String? = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

internal fun JsonObject.long(key: String): Long? =
    (get(key) as? JsonPrimitive)?.let { it.longOrNull ?: it.contentOrNull?.toDoubleOrNull()?.toLong() }

internal fun JsonObject.bool(key: String): Boolean? = (get(key) as? JsonPrimitive)?.booleanOrNull
