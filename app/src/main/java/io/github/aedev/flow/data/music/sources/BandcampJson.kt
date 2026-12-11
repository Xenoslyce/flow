package io.github.aedev.flow.data.music.sources

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import java.time.ZoneOffset

/**
 * What Flow reads from Bandcamp: the site search's answer, a track's details from the API the
 * Bandcamp app uses, and the `data-tralbum` block a track page carries for its own player. Pure,
 * so the tests read the same shapes the app does.
 */
internal object BandcampJson {
    private val json = Json { ignoreUnknownKeys = true }
    private val TRALBUM = Regex("""data-tralbum="([^"]*)"""")
    private val BAND = Regex("""data-band="([^"]*)"""")

    /** The track rows of a search answer. */
    fun searchSongs(body: String): List<SourceSong> {
        val root = parse(body) as? JsonObject ?: return emptyList()
        val results = root.obj("auto")?.get("results") as? JsonArray ?: return emptyList()
        return results.mapNotNull { row ->
            val item = row as? JsonObject ?: return@mapNotNull null
            if (item.string("type") != "t") return@mapNotNull null
            val trackId = item.long("id") ?: return@mapNotNull null
            val bandId = item.long("band_id") ?: return@mapNotNull null
            val title =
                item
                    .string("name")
                    ?.trim()
                    .orEmpty()
                    .ifEmpty { return@mapNotNull null }
            SourceSong(
                id = ExternalMusicIds.bandcamp(bandId, trackId),
                title = title,
                artist = item.string("band_name").orEmpty(),
                artworkUrl = item.string("img")?.takeIf { it.startsWith("https://") } ?: artUrl(item.long("art_id")),
                durationSeconds = 0,
                pageUrl = pageUrl(item),
                album = item.string("album_name").orEmpty(),
            )
        }
    }

    /** The search request body: tracks only, a full page of them. */
    fun searchRequest(query: String): String =
        JsonObject(
            mapOf(
                "search_text" to JsonPrimitive(query),
                "search_filter" to JsonPrimitive("t"),
                "full_page" to JsonPrimitive(true),
                "fan_id" to JsonNull,
            ),
        ).toString()

    /** The MP3 a track's details point at; Bandcamp streams every track it lets anyone hear as 128 kbit MP3. */
    fun detailsStream(body: String): String? {
        val root = parse(body) as? JsonObject ?: return null
        val track = (root["tracks"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        return track.obj("streaming_url")?.string(MP3_128)?.takeIf { it.startsWith("http") }
    }

    /** A track's details as a song, for the length search does not give. */
    fun detailsSong(body: String): SourceSong? {
        val root = parse(body) as? JsonObject ?: return null
        val track = (root["tracks"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val bandId = root.obj("band")?.long("band_id") ?: track.long("band_id") ?: return null
        val trackId = track.long("track_id") ?: root.long("id") ?: return null
        return SourceSong(
            id = ExternalMusicIds.bandcamp(bandId, trackId),
            title = track.string("title") ?: root.string("title").orEmpty(),
            artist = root.string("tralbum_artist") ?: root.obj("band")?.string("name").orEmpty(),
            artworkUrl = artUrl(root.long("art_id")),
            durationSeconds = track.long("duration")?.toInt() ?: 0,
            pageUrl = root.string("bandcamp_url").orEmpty(),
            album = root.string("album_title").orEmpty(),
            year = root.long("release_date")?.let(::yearOfEpochSeconds),
        )
    }

    /** The song a track page shows, read from its own player data; null for an album page or a page without it. */
    fun pageSong(
        html: String,
        pageUrl: String,
    ): SourceSong? {
        val tralbum =
            TRALBUM
                .find(html)
                ?.groupValues
                ?.get(1)
                ?.let(::unescape)
                ?.let(::parse) as? JsonObject ?: return null
        if (tralbum.string("item_type") != "track") return null
        val current = tralbum.obj("current")
        val info = (tralbum["trackinfo"] as? JsonArray)?.firstOrNull() as? JsonObject
        val trackId = info?.long("track_id") ?: info?.long("id") ?: tralbum.long("id") ?: return null
        val band =
            BAND
                .find(html)
                ?.groupValues
                ?.get(1)
                ?.let(::unescape)
                ?.let(::parse) as? JsonObject
        val bandId = current?.long("band_id") ?: band?.long("id") ?: return null
        return SourceSong(
            id = ExternalMusicIds.bandcamp(bandId, trackId),
            title = info?.string("title") ?: current?.string("title").orEmpty(),
            artist = tralbum.string("artist") ?: band?.string("name").orEmpty(),
            artworkUrl = artUrl(tralbum.long("art_id")),
            durationSeconds = info?.long("duration")?.toInt() ?: 0,
            pageUrl = pageUrl,
            year = current?.string("release_date")?.let(::yearOfDate),
        )
    }

    /** The details API address of a track. */
    fun detailsUrl(
        bandId: Long,
        trackId: Long,
    ): String = "https://bandcamp.com/api/mobile/24/tralbum_details?band_id=$bandId&tralbum_type=t&tralbum_id=$trackId"

    /** Bandcamp's cover at 700 pixels square. */
    fun artUrl(artId: Long?): String = artId?.takeIf { it > 0 }?.let { "https://f4.bcbits.com/img/a${it}_16.jpg" }.orEmpty()

    private fun pageUrl(item: JsonObject): String {
        val path = item.string("item_url_path").orEmpty()
        return if (path.startsWith("https://")) path else item.string("item_url_root").orEmpty() + path
    }

    /** The five entities an HTML attribute escapes; `&amp;` last so an escaped entity stays text. */
    internal fun unescape(attribute: String): String =
        attribute
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")

    /** "07 Mar 2021 00:00:00 GMT" or an ISO date. */
    private fun yearOfDate(date: String): Int? = Regex("""\b(19|20)\d{2}\b""").find(date)?.value?.toIntOrNull()

    private fun yearOfEpochSeconds(seconds: Long): Int? =
        seconds.takeIf { it > 0 }?.let { Instant.ofEpochSecond(it).atZone(ZoneOffset.UTC).year }

    private fun parse(body: String): JsonElement? = runCatching { json.parseToJsonElement(body) }.getOrNull()

    private const val MP3_128 = "mp3-128"
}
