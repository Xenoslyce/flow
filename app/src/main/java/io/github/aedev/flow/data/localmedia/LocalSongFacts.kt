package io.github.aedev.flow.data.localmedia

import io.github.aedev.flow.data.music.model.MusicTrack

/**
 * What one song's file and tags say on their own, before the library names, joins or covers it.
 * Every copy of a [LocalSong] shares one, so filing a library works nothing out twice. It never
 * takes part in a song's equality: two songs equal before it existed are equal with it.
 */
class LocalSongFacts internal constructor(
    internal val item: LocalMediaItem,
    internal val metadata: LocalSongMetadata,
    /** The library's shared keys; null works each one out alone. */
    private val keys: LocalKeys? = null,
) {
    private val parsedTitle: LocalSongTitle by lazy { localSongTitle(item) }

    internal val title: String get() = parsedTitle.title

    internal val rawIdentifier: String? get() = parsedTitle.rawIdentifier

    internal val track: MusicTrack by lazy { item.toMusicTrack(title) }

    internal val credits: List<String> by lazy {
        metadata.credits
            .map(String::trim)
            .filter(String::isNotEmpty)
            .ifEmpty { listOfNotNull(item.artist.trim().takeIf(String::isNotEmpty)) }
    }

    /** Each credit's identity, in credit order and one for one, repeats kept. */
    internal val creditKeyList: List<String> by lazy { credits.map { keys?.artist(it) ?: localArtistKey(it) } }

    internal val creditKeys: List<String> by lazy { creditKeyList.distinct() }

    internal val artistSource: LocalArtistSource? by lazy {
        credits.firstOrNull()?.let { classifyLocalArtist(it, metadata.artistSource ?: LocalArtistSource.TAG) }
    }

    internal val albumArtist: String by lazy { metadata.albumArtist.trim() }

    internal val albumArtistKey: String? by lazy { albumArtist.takeIf(String::isNotEmpty)?.let { keys?.artist(it) ?: localArtistKey(it) } }

    internal val artistKey: String by lazy { albumArtistKey ?: creditKeys.firstOrNull() ?: UNKNOWN_ARTIST_KEY }

    internal val artistKeys: List<String> by lazy {
        (listOfNotNull(albumArtistKey) + creditKeys).distinct().ifEmpty { listOf(UNKNOWN_ARTIST_KEY) }
    }

    internal val displayArtistKey: String by lazy { creditKeys.joinToString(CREDIT_KEY_SEPARATOR).ifEmpty { artistKey } }

    internal val album: String by lazy { item.album.trim().ifEmpty { UNKNOWN_ALBUM } }

    internal val ownAlbumKey: String by lazy { localAlbumIdentity(albumArtist, item.album, folderKey, keys) }

    /** The album's name and folder, which folder-mates on one album share. */
    internal val albumPlace: Pair<String, String> by lazy {
        (keys?.name(item.album) ?: localNameKey(item.album)) to (keys?.folder(folderKey) ?: localFolderIdentity(folderKey))
    }

    internal val genre: String by lazy { metadata.genre.trim().ifEmpty { UNKNOWN_GENRE } }

    internal val genreKey: String by lazy { keys?.identity(genre) ?: localIdentityKey(genre) }

    internal val discNumber: Int by lazy {
        metadata.discNumber ?: item.track.takeIf { it >= DISK_TRACK_BASE }?.div(DISK_TRACK_BASE) ?: 0
    }

    internal val trackNumber: Int by lazy {
        metadata.trackNumber ?: item.track.takeIf { it > 0 }?.rem(DISK_TRACK_BASE) ?: 0
    }

    internal val container: LocalAudioContainer by lazy { localAudioContainer(item.fileName) }

    internal val folderKey: String by lazy { localFolderKey(item) }

    internal val titleKey: String by lazy { localTitleKey(title) }

    internal val sortKey: String by lazy { localSortKey(title) }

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

/** MediaStore keeps disc and track in one number: disc x 1000 + track. */
private const val DISK_TRACK_BASE = 1_000
