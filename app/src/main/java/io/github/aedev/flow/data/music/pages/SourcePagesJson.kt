package io.github.aedev.flow.data.music.pages

import io.github.aedev.flow.data.music.sources.BandcampJson
import io.github.aedev.flow.data.music.sources.ExternalMusicIds
import io.github.aedev.flow.data.music.sources.SoundCloudJson
import io.github.aedev.flow.data.music.sources.SourceSong
import io.github.aedev.flow.data.music.sources.long
import io.github.aedev.flow.data.music.sources.obj
import io.github.aedev.flow.data.music.sources.string
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import java.time.ZoneOffset

/** Who an artist page is about, as the site describes them. */
data class SourceArtistInfo(
    val name: String,
    val photoUrl: String,
    val bio: String,
    val pageUrl: String,
    val followers: Long = 0,
)

/** One release on an artist page: an album, a single or a playlist, and the page it opens. */
data class SourceRelease(
    val page: SourcePage,
    val title: String,
    val artist: String,
    val artworkUrl: String,
    val year: Int?,
    val isAlbum: Boolean,
)

/** A release's songs, with what its page header shows. */
data class SourceReleaseRead(
    val title: String,
    val artist: String,
    val artworkUrl: String,
    val year: Int?,
    val pageUrl: String,
    val description: String,
    val songs: List<SourceSong>,
    /** The artist page the header's name opens. */
    val artistPage: SourcePage?,
    val isAlbum: Boolean,
)

/**
 * Fork: the artist and release pages Flow reads from Bandcamp and SoundCloud, in the shapes their
 * own apps read: Bandcamp's `band_details` (as NewPipe reads an artist) and `tralbum_details` for a
 * whole release (as Camper reads an album); SoundCloud's api-v2 user, uploads, sets and set, as
 * NewPipe reads them. Pure, so the shapes can be checked without the network.
 */
internal object SourcePagesJson {
    private val json = Json { ignoreUnknownKeys = true }

    /** The body Bandcamp's `band_details` is asked with. */
    fun bandDetailsRequest(bandId: Long): String = JsonObject(mapOf("band_id" to JsonPrimitive(bandId))).toString()

    /** Where Bandcamp's `band_details` is posted, as NewPipe asks it. */
    const val BAND_DETAILS_URL = "https://bandcamp.com/api/mobile/22/band_details"

    /** A whole release's `tralbum_details`, asked as the Bandcamp app asks a track's. */
    fun releaseUrl(
        bandId: Long,
        itemId: Long,
        isAlbum: Boolean,
    ): String =
        "https://bandcamp.com/api/mobile/${BandcampJson.DETAILS_VERSIONS.first()}/tralbum_details" +
            "?band_id=$bandId&tralbum_type=${if (isAlbum) "a" else "t"}&tralbum_id=$itemId"

    /** The body `tralbum_details` is asked with for a whole release: "a" for an album, "t" for a track. */
    fun releaseRequest(
        bandId: Long,
        itemId: Long,
        isAlbum: Boolean,
    ): String =
        JsonObject(
            mapOf(
                "band_id" to JsonPrimitive(bandId),
                "tralbum_type" to JsonPrimitive(if (isAlbum) "a" else "t"),
                "tralbum_id" to JsonPrimitive(itemId),
            ),
        ).toString()

    /** A Bandcamp artist and their releases, newest first as Bandcamp lists them. */
    fun bandArtist(body: String): Pair<SourceArtistInfo, List<SourceRelease>>? {
        val root = parse(body) as? JsonObject ?: return null
        val name =
            root
                .string("name")
                ?.trim()
                .orEmpty()
                .ifEmpty { return null }
        val info =
            SourceArtistInfo(
                name = name,
                photoUrl =
                    root
                        .long("bio_image_id")
                        ?.takeIf { it > 0 }
                        ?.let { "https://f4.bcbits.com/img/${it}_10.jpg" }
                        .orEmpty(),
                bio = root.string("bio")?.trim().orEmpty(),
                pageUrl = root.string("bandcamp_url")?.replace("http://", "https://").orEmpty(),
            )
        val releases =
            (root["discography"] as? JsonArray)
                .orEmpty()
                .mapNotNull { row ->
                    val item = row as? JsonObject ?: return@mapNotNull null
                    val itemId = item.long("item_id") ?: return@mapNotNull null
                    val bandId = item.long("band_id") ?: return@mapNotNull null
                    val isAlbum =
                        when (item.string("item_type")) {
                            "album" -> true
                            "track" -> false
                            else -> return@mapNotNull null
                        }
                    SourceRelease(
                        page = SourcePage.BandcampRelease(bandId, itemId, isAlbum),
                        title =
                            item
                                .string("title")
                                ?.trim()
                                .orEmpty()
                                .ifEmpty { return@mapNotNull null },
                        artist = item.string("artist_name")?.takeIf(String::isNotBlank) ?: item.string("band_name").orEmpty(),
                        artworkUrl = BandcampJson.artUrl(item.long("art_id")),
                        year = item.string("release_date")?.let(::yearOf),
                        isAlbum = isAlbum,
                    )
                }
        return info to releases
    }

    /** A whole Bandcamp release from `tralbum_details`: every track it lets anyone hear, in order. */
    fun bandRelease(
        body: String,
        isAlbum: Boolean,
    ): SourceReleaseRead? {
        val root = parse(body) as? JsonObject ?: return null
        val band = root.obj("band")
        val bandId = band?.long("band_id") ?: root.long("band_id")
        val artist = root.string("tralbum_artist")?.takeIf(String::isNotBlank) ?: band?.string("name").orEmpty()
        val title = root.string("title")?.trim().orEmpty()
        val pageUrl = root.string("bandcamp_url")?.replace("http://", "https://").orEmpty()
        val cover = BandcampJson.artUrl(root.long("art_id"))
        val year = root.long("release_date")?.takeIf { it > 0 }?.let { Instant.ofEpochSecond(it).atZone(ZoneOffset.UTC).year }
        val songs =
            (root["tracks"] as? JsonArray)
                .orEmpty()
                .mapNotNull { row ->
                    val track = row as? JsonObject ?: return@mapNotNull null
                    if (track.obj("streaming_url")?.string(MP3_128) == null) return@mapNotNull null
                    val trackBand = track.long("band_id") ?: bandId ?: return@mapNotNull null
                    val trackId = track.long("track_id") ?: track.long("id") ?: return@mapNotNull null
                    SourceSong(
                        id = ExternalMusicIds.bandcamp(trackBand, trackId),
                        title =
                            track
                                .string("title")
                                ?.trim()
                                .orEmpty()
                                .ifEmpty { return@mapNotNull null },
                        artist = track.string("band_name")?.takeIf(String::isNotBlank) ?: artist,
                        artworkUrl = BandcampJson.artUrl(track.long("art_id")).ifEmpty { cover },
                        durationSeconds = track.long("duration")?.toInt() ?: 0,
                        pageUrl = pageUrl,
                        album = if (isAlbum) title else "",
                        year = year,
                    )
                }
        if (title.isEmpty() && songs.isEmpty()) return null
        return SourceReleaseRead(
            title = title.ifEmpty { songs.first().title },
            artist = artist,
            artworkUrl = cover,
            year = year,
            pageUrl = pageUrl,
            description = root.string("about")?.trim().orEmpty(),
            songs = songs,
            artistPage = bandId?.let(SourcePage::BandcampArtist),
            isAlbum = isAlbum,
        )
    }

    /** The album a track's `tralbum_details` names it on; null for a track released on its own. */
    fun albumOfTrack(body: String): SourcePage.BandcampRelease? {
        val root = parse(body) as? JsonObject ?: return null
        val album = root.long("album_id")?.takeIf { it > 0 } ?: return null
        val band = root.obj("band")?.long("band_id") ?: root.long("band_id") ?: return null
        return SourcePage.BandcampRelease(band, album, isAlbum = true)
    }

    /** A SoundCloud account as an artist. */
    fun soundCloudUser(body: String): Pair<Long, SourceArtistInfo>? {
        val user = parse(body) as? JsonObject ?: return null
        if (user.string("kind") != null && user.string("kind") != "user") return null
        val id = user.long("id") ?: return null
        val name =
            user
                .string("username")
                ?.trim()
                .orEmpty()
                .ifEmpty { return null }
        return id to
            SourceArtistInfo(
                name = name,
                photoUrl = user.string("avatar_url")?.replace("-large.", "-t500x500.").orEmpty(),
                bio = user.string("description")?.trim().orEmpty(),
                pageUrl = user.string("permalink_url").orEmpty(),
                followers = user.long("followers_count") ?: 0,
            )
    }

    /** A page of an account's albums or playlists. */
    fun soundCloudSets(body: String): List<SourceRelease> {
        val rows = (parse(body) as? JsonObject)?.get("collection") as? JsonArray ?: return emptyList()
        return rows.mapNotNull { row ->
            val set = row as? JsonObject ?: return@mapNotNull null
            if (set.string("kind") != null && set.string("kind") != "playlist") return@mapNotNull null
            val id = set.long("id") ?: return@mapNotNull null
            SourceRelease(
                page = SourcePage.SoundCloudSet(id),
                title =
                    set
                        .string("title")
                        ?.trim()
                        .orEmpty()
                        .ifEmpty { return@mapNotNull null },
                artist = set.obj("user")?.string("username").orEmpty(),
                artworkUrl = setArtwork(set),
                year = (set.string("release_date") ?: set.string("created_at"))?.let(::yearOf),
                isAlbum = set.string("set_type") == "album" || set.bool("is_album") == true,
            )
        }
    }

    /**
     * A SoundCloud set: its header, the songs whose full rows it carries, and the ids of the rest,
     * which SoundCloud sends as ids alone past the first few and are read with [soundCloudTracks].
     */
    fun soundCloudSet(body: String): Pair<SourceReleaseRead, List<Long>>? {
        val set = parse(body) as? JsonObject ?: return null
        val rows = (set["tracks"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val songs = rows.filter { it.string("title") != null }.mapNotNull(SoundCloudJson::song)
        val missing = rows.filter { it.string("title") == null }.mapNotNull { it.long("id") }
        val user = set.obj("user")
        val read =
            SourceReleaseRead(
                title =
                    set
                        .string("title")
                        ?.trim()
                        .orEmpty()
                        .ifEmpty { return null },
                artist = user?.string("username").orEmpty(),
                artworkUrl = setArtwork(set),
                year = (set.string("release_date") ?: set.string("created_at"))?.let(::yearOf),
                pageUrl = set.string("permalink_url").orEmpty(),
                description = set.string("description")?.trim().orEmpty(),
                songs = songs,
                artistPage = user?.long("id")?.let { SourcePage.SoundCloudArtist(it.toString()) },
                isAlbum = set.string("set_type") == "album" || set.bool("is_album") == true,
            )
        return read to missing
    }

    /** The songs of a `tracks?ids=` answer, in the order [ids] asked for them. */
    fun soundCloudTracks(
        body: String,
        ids: List<Long>,
    ): List<SourceSong> {
        val rows = (parse(body) as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val byId = rows.associateBy { it.long("id") }
        return ids.mapNotNull { id -> byId[id]?.let(SoundCloudJson::song) }
    }

    /** The account a soundcloud.com song address belongs to: its first path segment. */
    fun soundCloudAccountUrl(songUrl: String): String? {
        val uri = runCatching { java.net.URI(songUrl.trim()) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (host != "soundcloud.com" && host != "www.soundcloud.com" && host != "m.soundcloud.com") return null
        val account =
            uri.path
                .orEmpty()
                .trim('/')
                .substringBefore('/')
                .takeIf { ACCOUNT.matches(it) } ?: return null
        return "https://soundcloud.com/$account"
    }

    private fun setArtwork(set: JsonObject): String {
        val own = set.string("artwork_url")
        val firstTrack = (set["tracks"] as? JsonArray)?.firstNotNullOfOrNull { (it as? JsonObject)?.string("artwork_url") }
        val avatar = set.obj("user")?.string("avatar_url")
        return (own ?: firstTrack ?: avatar).orEmpty().replace("-large.", "-t500x500.")
    }

    private fun yearOf(date: String): Int? = YEAR.find(date)?.value?.toIntOrNull()

    private fun parse(body: String): JsonElement? = runCatching { json.parseToJsonElement(body) }.getOrNull()

    private fun JsonObject.bool(key: String): Boolean? = (get(key) as? JsonPrimitive)?.content?.toBooleanStrictOrNull()

    private val YEAR = Regex("""\b(19|20)\d{2}\b""")
    private val ACCOUNT = Regex("""[A-Za-z0-9_-]+""")
    private const val MP3_128 = "mp3-128"
}
