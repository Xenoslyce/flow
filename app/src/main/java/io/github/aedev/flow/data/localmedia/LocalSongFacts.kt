package io.github.aedev.flow.data.localmedia

import io.github.aedev.flow.data.music.model.MusicTrack

/**
 * What one song's file and tags say on their own, before the library names, joins or covers it.
 * Every copy of a [LocalSong] shares one, so filing a library works nothing out twice. It never
 * takes part in a song's equality: two songs equal before it existed are equal with it.
 *
 * Each fact is worked out the first time it is read and kept in a field of its own, not in a
 * `lazy` delegate: a library holds one of these per song, and twenty delegates cost about a
 * kilobyte a song plus a hop on every read. Two threads may both work a fact out; they get the
 * same value, and the volatile field publishes it whole.
 */
class LocalSongFacts internal constructor(
    internal val item: LocalMediaItem,
    internal val metadata: LocalSongMetadata,
    /** The library's shared keys; null works each one out alone. */
    private val keys: LocalKeys? = null,
) {
    @Volatile private var parsedTitle: LocalSongTitle? = null

    @Volatile private var people: Credits? = null

    @Volatile private var trackCache: MusicTrack? = null

    @Volatile private var albumArtistCache: String? = null

    @Volatile private var displayArtistKeyCache: String? = null

    @Volatile private var albumCache: String? = null

    @Volatile private var ownAlbumKeyCache: String? = null

    @Volatile private var albumPlaceCache: Pair<String, String>? = null

    @Volatile private var genreCache: String? = null

    @Volatile private var genreKeyCache: String? = null

    @Volatile private var containerCache: LocalAudioContainer? = null

    @Volatile private var folderKeyCache: String? = null

    @Volatile private var titleKeyCache: String? = null

    @Volatile private var sortKeyCache: String? = null

    private val titleParts: LocalSongTitle get() = parsedTitle ?: localSongTitle(item).also { parsedTitle = it }

    private val credited: Credits get() = people ?: Credits(item, metadata, albumArtist, keys).also { people = it }

    internal val title: String get() = titleParts.title

    internal val rawIdentifier: String? get() = titleParts.rawIdentifier

    internal val track: MusicTrack get() = trackCache ?: item.toMusicTrack(title).also { trackCache = it }

    internal val credits: List<String> get() = credited.credits

    /** Each credit's identity, in credit order and one for one, repeats kept. */
    internal val creditKeyList: List<String> get() = credited.keyList

    internal val creditKeys: List<String> get() = credited.unique

    internal val artistSource: LocalArtistSource? get() = credited.source

    internal val albumArtist: String get() = albumArtistCache ?: metadata.albumArtist.trim().also { albumArtistCache = it }

    internal val albumArtistKey: String? get() = credited.albumArtistKey

    internal val artistKey: String get() = credited.artistKey

    internal val artistKeys: List<String> get() = credited.artistKeys

    internal val displayArtistKey: String
        get() =
            displayArtistKeyCache
                ?: creditKeys.joinToString(CREDIT_KEY_SEPARATOR).ifEmpty { artistKey }.also { displayArtistKeyCache = it }

    internal val album: String get() =
        albumCache ?: item.album
            .trim()
            .ifEmpty { UNKNOWN_ALBUM }
            .also { albumCache = it }

    internal val ownAlbumKey: String
        get() = ownAlbumKeyCache ?: localAlbumIdentity(albumArtist, item.album, folderKey, keys).also { ownAlbumKeyCache = it }

    /** The album's name and folder, which folder-mates on one album share. */
    internal val albumPlace: Pair<String, String>
        get() =
            albumPlaceCache
                ?: (
                    (keys?.name(item.album) ?: localNameKey(item.album)) to
                        (keys?.folder(folderKey) ?: localFolderIdentity(folderKey))
                ).also { albumPlaceCache = it }

    internal val genre: String get() =
        genreCache ?: metadata.genre
            .trim()
            .ifEmpty { UNKNOWN_GENRE }
            .also { genreCache = it }

    internal val genreKey: String get() = genreKeyCache ?: (keys?.identity(genre) ?: localIdentityKey(genre)).also { genreKeyCache = it }

    internal val discNumber: Int
        get() = metadata.discNumber ?: item.track.takeIf { it >= DISK_TRACK_BASE }?.div(DISK_TRACK_BASE) ?: 0

    internal val trackNumber: Int
        get() = metadata.trackNumber ?: item.track.takeIf { it > 0 }?.rem(DISK_TRACK_BASE) ?: 0

    internal val container: LocalAudioContainer
        get() = containerCache ?: localAudioContainer(item.fileName).also { containerCache = it }

    internal val folderKey: String get() = folderKeyCache ?: localFolderKey(item).also { folderKeyCache = it }

    internal val titleKey: String get() = titleKeyCache ?: localTitleKey(title).also { titleKeyCache = it }

    internal val sortKey: String get() = sortKeyCache ?: localSortKey(title).also { sortKeyCache = it }

    /** Whether an album this song is filed under, joined to [joinedAlbumKey] or not, can share one cover (#807). */
    internal fun sharesAlbumArtwork(joinedAlbumKey: String?): Boolean {
        val album = item.album.trim()
        return albumArtist.isNotEmpty() || joinedAlbumKey != null ||
            (album.isNotEmpty() && !album.equals(item.folderName.trim(), ignoreCase = true))
    }

    override fun equals(other: Any?): Boolean = other is LocalSongFacts

    override fun hashCode(): Int = 0

    override fun toString(): String = "LocalSongFacts"
}

/** Who a song credits and the artist keys that follow from it, worked out together because filing reads them together. */
private class Credits(
    item: LocalMediaItem,
    metadata: LocalSongMetadata,
    albumArtist: String,
    keys: LocalKeys?,
) {
    val credits: List<String> =
        metadata.credits
            .map(String::trim)
            .filter(String::isNotEmpty)
            .ifEmpty { listOfNotNull(item.artist.trim().takeIf(String::isNotEmpty)) }

    val keyList: List<String> = credits.map { keys?.artist(it) ?: localArtistKey(it) }

    val unique: List<String> = keyList.distinct()

    val source: LocalArtistSource? =
        credits.firstOrNull()?.let { classifyLocalArtist(it, metadata.artistSource ?: LocalArtistSource.TAG) }

    val albumArtistKey: String? = albumArtist.takeIf(String::isNotEmpty)?.let { keys?.artist(it) ?: localArtistKey(it) }

    val artistKey: String = albumArtistKey ?: unique.firstOrNull() ?: UNKNOWN_ARTIST_KEY

    val artistKeys: List<String> =
        (listOfNotNull(albumArtistKey) + unique).distinct().ifEmpty { listOf(UNKNOWN_ARTIST_KEY) }
}

/** MediaStore keeps disc and track in one number: disc x 1000 + track. */
private const val DISK_TRACK_BASE = 1_000
