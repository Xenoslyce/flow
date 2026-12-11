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
    private val RECOMMENDATIONS = Regex("""recommended-album|recommendations[-_]container|id="recommendations""", RegexOption.IGNORE_CASE)
    private val SUBDOMAIN = Regex("""[a-z0-9][a-z0-9-]*""")
    private val SLUG = Regex("""[A-Za-z0-9][A-Za-z0-9_-]*""")
    private val RELEASE_LINK = Regex("""href="(https://[a-z0-9-]+\.bandcamp\.com/(?:album|track)/[^"?#]+)""")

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
                // The answer's own "img" address no longer opens, so the cover comes from its art id.
                artworkUrl = artUrl(item.long("art_id")).ifEmpty { item.string("img")?.takeIf { it.startsWith("https://") }.orEmpty() },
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

    /**
     * The MP3 a track page's own player plays, the way the site streams it: the first track's
     * `file` in its `data-tralbum` block. Null for a page without one, such as a paid-only track.
     */
    fun pageStream(html: String): String? {
        val tralbum = tralbumOf(html) ?: return null
        val info = (tralbum["trackinfo"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        return info.obj("file")?.string(MP3_128)?.takeIf { it.startsWith("http") }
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
        val tralbum = tralbumOf(html) ?: return null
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

    /**
     * The releases a page recommends ("you may also like", "fans also bought"), as their page
     * addresses: every Bandcamp album or track link after the page's recommendations begin, without
     * the page itself, each once. Bandcamp tags those links with a `from` parameter, dropped here.
     */
    fun recommendedLinks(
        html: String,
        pageUrl: String,
    ): List<String> {
        val start = RECOMMENDATIONS.find(html)?.range?.first ?: return emptyList()
        val own = pageUrl.substringBefore('?').trimEnd('/')
        return RELEASE_LINK
            .findAll(html, start)
            .map { unescape(it.groupValues[1]).trimEnd('/') }
            .filter { it != own }
            .distinct()
            .toList()
    }

    /**
     * The release pages Bandcamp's discover list names, in its order: each row's `url_hints` give
     * the artist's subdomain, the release's slug and whether it is an album or a track, as Camper
     * reads them. Rows on a custom domain or without hints are skipped.
     */
    fun discoverLinks(body: String): List<String> {
        val items = (parse(body) as? JsonObject)?.get("items") as? JsonArray ?: return emptyList()
        return items
            .mapNotNull { row ->
                val hints = (row as? JsonObject)?.obj("url_hints") ?: return@mapNotNull null
                val subdomain = hints.string("subdomain")?.takeIf { SUBDOMAIN.matches(it) } ?: return@mapNotNull null
                val slug = hints.string("slug")?.takeIf { SLUG.matches(it) } ?: return@mapNotNull null
                val kind = if (hints.string("item_type") == "t") "track" else "album"
                "https://$subdomain.bandcamp.com/$kind/$slug"
            }.distinct()
    }

    /** Bandcamp's discover list address; [sort] is "top" (best selling), "new" or "rec" (staff picks). */
    fun discoverUrl(
        sort: String,
        genre: String = "all",
        page: Int = 0,
    ): String = "https://bandcamp.com/api/discover/2/get?g=$genre&s=$sort&p=$page&f=all&w=0"

    /**
     * The track a release page offers first: a track page's own song, or an album's featured
     * track, else its first track with a free stream. Null when the page lets nothing play.
     */
    fun featuredSong(
        html: String,
        pageUrl: String,
    ): SourceSong? {
        pageSong(html, pageUrl)?.let { return it }
        val tralbum = tralbumOf(html) ?: return null
        if (tralbum.string("item_type") != "album") return null
        val band =
            BAND
                .find(html)
                ?.groupValues
                ?.get(1)
                ?.let(::unescape)
                ?.let(::parse) as? JsonObject
        val bandId = tralbum.obj("current")?.long("band_id") ?: band?.long("id") ?: return null
        val playable =
            (tralbum["trackinfo"] as? JsonArray)
                .orEmpty()
                .mapNotNull { it as? JsonObject }
                .filter { info -> (info["file"] as? JsonObject)?.string(MP3_128) != null }
        val featured = tralbum.long("featured_track_id")
        val info = playable.firstOrNull { (it.long("track_id") ?: it.long("id")) == featured } ?: playable.firstOrNull() ?: return null
        val trackId = info.long("track_id") ?: info.long("id") ?: return null
        val path = info.string("title_link")
        return SourceSong(
            id = ExternalMusicIds.bandcamp(bandId, trackId),
            title = info.string("title").orEmpty().ifEmpty { return null },
            artist = info.string("artist")?.takeIf(String::isNotBlank) ?: tralbum.string("artist") ?: band?.string("name").orEmpty(),
            artworkUrl = artUrl(tralbum.long("art_id")),
            durationSeconds = info.long("duration")?.toInt() ?: 0,
            pageUrl = if (path != null && path.startsWith("/")) pageUrl.substringBefore("/album/") + path else pageUrl,
            album = tralbum.obj("current")?.string("title").orEmpty(),
            year = tralbum.obj("current")?.string("release_date")?.let(::yearOfDate),
        )
    }

    /** The details API address of a track, in the app API's [version]; 24 first, then 22, which NewPipe uses. */
    fun detailsUrl(
        bandId: Long,
        trackId: Long,
        version: Int = DETAILS_VERSIONS.first(),
    ): String = "https://bandcamp.com/api/mobile/$version/tralbum_details?band_id=$bandId&tralbum_type=t&tralbum_id=$trackId"

    /** The app API versions tried for a track's details, newest first. */
    val DETAILS_VERSIONS = listOf(24, 22)

    /** The details API address a details request posts to, as Camper asks it. */
    const val DETAILS_POST_URL = "https://bandcamp.com/api/mobile/24/tralbum_details"

    /** The body of a posted details request for one track. */
    fun detailsRequest(
        bandId: Long,
        trackId: Long,
    ): String =
        JsonObject(
            mapOf(
                "band_id" to JsonPrimitive(bandId),
                "tralbum_type" to JsonPrimitive("t"),
                "tralbum_id" to JsonPrimitive(trackId),
            ),
        ).toString()

    /**
     * Whether [url] is Bandcamp's own stream redirect, which the details give in place of the file:
     * it answers with the file server's address, which the player then opens itself.
     */
    fun isStreamRedirect(url: String): Boolean = "/stream_redirect" in url.substringBefore('?')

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

    private fun tralbumOf(html: String): JsonObject? =
        TRALBUM
            .find(html)
            ?.groupValues
            ?.get(1)
            ?.let(::unescape)
            ?.let(::parse) as? JsonObject

    private fun parse(body: String): JsonElement? = runCatching { json.parseToJsonElement(body) }.getOrNull()

    private const val MP3_128 = "mp3-128"
}
