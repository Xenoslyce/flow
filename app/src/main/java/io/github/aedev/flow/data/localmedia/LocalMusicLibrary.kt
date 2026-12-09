package io.github.aedev.flow.data.localmedia

import io.github.aedev.flow.utils.foldForSearch

/** The audio containers a local song's file extension can name. */
enum class LocalAudioContainer {
    MP3,
    M4A,
    MP4,
    FLAC,
    OGG,
    OPUS,
    WAV,
    WEBM,
    AIFF,
    UNKNOWN,
}

/** Optional fields a tag reader can supply when MediaStore's columns do not carry them. */
data class LocalSongMetadata(
    val albumArtist: String = "",
    val genre: String = "",
    val year: Int? = null,
    val discNumber: Int? = null,
    val trackNumber: Int? = null,
)

/**
 * One device song with the identities the local library groups by. [item] is kept for playback,
 * sharing, deleting and inspecting, so this layer never replaces the file model.
 */
data class LocalSong(
    val item: LocalMediaItem,
    val metadata: LocalSongMetadata = LocalSongMetadata(),
) {
    val title: String by lazy { localSongTitle(item).title }

    /** The identifier hidden from the title, for the file-inspect sheet only. */
    val rawIdentifier: String? by lazy { localSongTitle(item).rawIdentifier }

    /** What the track row shows, not the album artist that groups it. */
    val displayArtist: String by lazy {
        item.artist
            .trim()
            .ifEmpty { metadata.albumArtist.trim() }
            .ifEmpty { UNKNOWN_ARTIST }
    }

    val albumArtist: String by lazy { metadata.albumArtist.trim() }

    /** The artist an album groups under: its album artist, otherwise the track's own artist. */
    val effectiveArtist: String by lazy { albumArtist.ifEmpty { displayArtist } }

    val artistKey: String by lazy { localArtistKey(effectiveArtist) }

    val displayArtistKey: String by lazy { localArtistKey(displayArtist) }

    val album: String by lazy { item.album.trim().ifEmpty { UNKNOWN_ALBUM } }

    val albumKey: String by lazy { localAlbumKey(effectiveArtist, album) }

    val genre: String by lazy { metadata.genre.trim().ifEmpty { UNKNOWN_GENRE } }

    val genreKey: String by lazy { localIdentityKey(genre) }

    val discNumber: Int by lazy {
        metadata.discNumber ?: item.track.takeIf { it >= DISK_TRACK_BASE }?.div(DISK_TRACK_BASE) ?: 0
    }

    val trackNumber: Int by lazy {
        metadata.trackNumber ?: item.track.takeIf { it > 0 }?.rem(DISK_TRACK_BASE) ?: 0
    }

    val year: Int? by lazy { metadata.year }

    val container: LocalAudioContainer by lazy { localAudioContainer(item.fileName) }

    val folderKey: String by lazy { localFolderKey(item) }

    val fileName: String get() = item.fileName

    val artworkUri: String? get() = item.artworkUri

    val durationMs: Long get() = item.durationMs

    val titleKey: String by lazy { localTitleKey(title) }

    /** One line when artist and album are the same text; otherwise the two distinct lines joined. */
    val displaySubtitle: String by lazy { localDisplaySubtitle(displayArtist, album) }

    val sortKey: String by lazy { localSortKey(title) }
}

data class LocalArtist(
    val key: String,
    val name: String,
    val songs: List<LocalSong>,
) {
    val albumCount: Int
        get() = songs.mapTo(LinkedHashSet()) { it.albumKey }.size

    val songCount: Int get() = songs.size

    val artworkUri: String?
        get() = songs.firstNotNullOfOrNull { it.artworkUri?.takeIf(String::isNotBlank) }
}

data class LocalAlbum(
    val key: String,
    val title: String,
    val artist: String,
    val artistKey: String,
    val year: Int?,
    val songs: List<LocalSong>,
) {
    val songCount: Int get() = songs.size

    val durationMs: Long get() = songs.sumOf(LocalSong::durationMs)

    val artworkUri: String?
        get() = songs.firstNotNullOfOrNull { it.artworkUri?.takeIf(String::isNotBlank) }

    val isCompilation: Boolean
        get() = songs.mapTo(LinkedHashSet()) { it.displayArtistKey }.size > 1 && songs.any { it.albumArtist.isNotBlank() }

    val sortKey: String by lazy { localSortKey(title) }
}

data class LocalGenre(
    val key: String,
    val name: String,
    val songs: List<LocalSong>,
) {
    val songCount: Int get() = songs.size
}

data class LocalFolder(
    val key: String,
    val name: String,
    val songs: List<LocalSong>,
) {
    val songCount: Int get() = songs.size
}

/** Songs, artists, albums, genres and folders derived from the same file list, with lookups by key. */
data class LocalMusicLibrary(
    val songs: List<LocalSong>,
    val artists: List<LocalArtist>,
    val albums: List<LocalAlbum>,
    val genres: List<LocalGenre>,
    val folders: List<LocalFolder>,
) {
    private val songsByArtistKey: Map<String, List<LocalSong>> by lazy {
        artists.associate { it.key to it.songs }
    }

    private val albumsByArtistKey: Map<String, List<LocalAlbum>> by lazy {
        albums.groupBy(LocalAlbum::artistKey)
    }

    private val songsByAlbumKey: Map<String, List<LocalSong>> by lazy {
        albums.associate { it.key to it.songs }
    }

    fun songsByArtist(key: String): List<LocalSong> = songsByArtistKey[key].orEmpty()

    fun albumsByArtist(key: String): List<LocalAlbum> = albumsByArtistKey[key].orEmpty()

    fun songsByAlbum(key: String): List<LocalSong> = songsByAlbumKey[key].orEmpty()

    fun album(key: String): LocalAlbum? = albums.firstOrNull { it.key == key }

    fun artist(key: String): LocalArtist? = artists.firstOrNull { it.key == key }

    companion object {
        val Empty = LocalMusicLibrary(emptyList(), emptyList(), emptyList(), emptyList(), emptyList())

        /**
         * Derives every entity from device songs. Album artists, genres and years are optional
         * metadata: MediaStore has no album-artist column, so a caller that reads tags supplies it.
         */
        fun fromItems(
            items: List<LocalMediaItem>,
            metadata: (LocalMediaItem) -> LocalSongMetadata = ::localSongMetadata,
        ): LocalMusicLibrary = fromSongs(items.filterNot(LocalMediaItem::isVideo).map { LocalSong(it, metadata(it)) })

        fun fromSongs(input: List<LocalSong>): LocalMusicLibrary {
            val songs = input.filter { !it.item.isVideo }
            val albums =
                songs
                    .groupBy(LocalSong::albumKey)
                    .map { (key, albumSongs) ->
                        val ordered = albumSongs.sortedWith(LocalTrackOrder.localAlbumOrder)
                        LocalAlbum(
                            key = key,
                            title = ordered.first().album,
                            artist = ordered.first().effectiveArtist,
                            artistKey = ordered.first().artistKey,
                            year = ordered.mapNotNull(LocalSong::year).minOrNull(),
                            songs = ordered,
                        )
                    }.sortedWith(compareBy(LocalAlbum::sortKey, LocalAlbum::title))
            val artistSongs =
                buildMap<String, MutableList<LocalSong>> {
                    songs.forEach { song ->
                        getOrPut(song.artistKey, ::mutableListOf).add(song)
                        if (song.displayArtistKey != song.artistKey) {
                            getOrPut(song.displayArtistKey, ::mutableListOf).add(song)
                        }
                    }
                }
            val artists =
                artistSongs
                    .map { (key, artistTracks) ->
                        LocalArtist(
                            key = key,
                            name =
                                artistTracks.first().let { song ->
                                    if (song.artistKey ==
                                        key
                                    ) {
                                        song.effectiveArtist
                                    } else {
                                        song.displayArtist
                                    }
                                },
                            songs = artistTracks.distinctBy { it.item.id }.sortedWith(compareBy(LocalSong::sortKey, LocalSong::title)),
                        )
                    }.sortedWith(compareBy({ it.sortKey }, LocalArtist::name))
            val genres =
                songs
                    .groupBy(LocalSong::genreKey)
                    .map { (key, genreSongs) ->
                        LocalGenre(
                            key = key,
                            name = genreSongs.first().genre,
                            songs = genreSongs.sortedWith(compareBy(LocalSong::sortKey, LocalSong::title)),
                        )
                    }.sortedWith(compareBy({ it.name == UNKNOWN_GENRE }, { localSortKey(it.name) }, LocalGenre::name))
            val folders =
                songs
                    .groupBy(LocalSong::folderKey)
                    .map { (key, folderSongs) ->
                        LocalFolder(
                            key = key,
                            name =
                                folderSongs
                                    .first()
                                    .item.folderName
                                    .trim()
                                    .ifEmpty { UNKNOWN_FOLDER },
                            songs = folderSongs.sortedWith(LocalTrackOrder.localAlbumOrder),
                        )
                    }.sortedWith(compareBy({ it.name == UNKNOWN_FOLDER }, { localSortKey(it.name) }, LocalFolder::name))
            return LocalMusicLibrary(
                songs = songs.sortedWith(compareBy(LocalSong::sortKey, LocalSong::title)),
                artists = artists,
                albums = albums,
                genres = genres,
                folders = folders,
            )
        }
    }
}

/** The title and hidden identifier chosen by the documented resolution chain. */
data class LocalSongTitle(
    val title: String,
    val rawIdentifier: String?,
)

/**
 * Embedded title, then an `Artist - Title` file name, then the file name without its extension,
 * then a stable generic label. Raw ids never become a title; they stay on [LocalSongTitle].
 */
fun localSongTitle(item: LocalMediaItem): LocalSongTitle {
    val embedded = item.title.trim()
    val stem = item.fileName.substringBeforeLast('.', item.fileName).trim()
    val parsed = stem.substringAfter(" - ", "").trim().takeIf(String::isNotEmpty)
    val candidates = listOf(embedded, parsed, stem).filterNotNull().filter(String::isNotEmpty)
    val raw = candidates.firstOrNull(::isRawLocalIdentifier)
    val title = candidates.firstOrNull { !isRawLocalIdentifier(it) }
    val fallback = localTrackNumber(item).takeIf { it > 0 }?.let { "Track $it" } ?: UNKNOWN_TITLE
    return LocalSongTitle(title ?: fallback, raw)
}

/** Whether [value] is a machine identifier the library must never show as a title. */
fun isRawLocalIdentifier(value: String): Boolean {
    val text = value.trim()
    return text.matches(YOUTUBE_ID) || text.matches(STREAM_ID) || text.matches(COPY_ID)
}

/** An artist name compared without case, accents, a leading article or a YouTube topic suffix. */
fun localArtistKey(name: String): String = localIdentityKey(name).removeSuffix(TOPIC_SUFFIX).trim()

/** The album key is album artist plus album, never the album alone. */
fun localAlbumKey(
    albumArtist: String,
    album: String,
): String = "${localIdentityKey(albumArtist)}\u0000${localIdentityKey(album)}"

/** Sorting ignores case, accents and a leading English article. */
fun localSortKey(value: String): String =
    value
        .foldForSearch()
        .replace(LEADING_ARTICLE, "")
        .trim()

fun localIdentityKey(value: String): String = value.foldForSearch().trim()

fun localTitleKey(value: String): String = localSortKey(value)

fun localDisplaySubtitle(
    artist: String,
    album: String,
): String {
    val artistText = artist.trim().ifEmpty { UNKNOWN_ARTIST }
    val albumText = album.trim().ifEmpty { UNKNOWN_ALBUM }
    return if (localIdentityKey(artistText) == localIdentityKey(albumText)) artistText else "$artistText • $albumText"
}

/** The tag fields the file list already holds for one item. */
fun localSongMetadata(item: LocalMediaItem): LocalSongMetadata =
    LocalSongMetadata(
        albumArtist = item.albumArtist,
        genre = item.genre,
        year = item.year,
        discNumber = item.discNumber.takeIf { it > 0 },
        trackNumber = item.trackNumber.takeIf { it > 0 },
    )

fun localFolderKey(item: LocalMediaItem): String =
    item.path
        .trim()
        .ifEmpty { item.folderName.trim() }
        .ifEmpty { UNKNOWN_FOLDER }

/** The container named by the file extension; the download path chooses its extension from the muxed file. */
fun localAudioContainer(fileName: String): LocalAudioContainer =
    when (fileName.substringAfterLast('.', "").lowercase()) {
        "mp3" -> LocalAudioContainer.MP3
        "m4a" -> LocalAudioContainer.M4A
        "mp4" -> LocalAudioContainer.MP4
        "flac" -> LocalAudioContainer.FLAC
        "ogg", "oga" -> LocalAudioContainer.OGG
        "opus" -> LocalAudioContainer.OPUS
        "wav", "wave" -> LocalAudioContainer.WAV
        "webm" -> LocalAudioContainer.WEBM
        "aif", "aiff" -> LocalAudioContainer.AIFF
        else -> LocalAudioContainer.UNKNOWN
    }

private fun localTrackNumber(item: LocalMediaItem): Int = if (item.track >= DISK_TRACK_BASE) item.track % DISK_TRACK_BASE else item.track

private val LocalArtist.sortKey: String get() = localSortKey(name)

private const val DISK_TRACK_BASE = 1_000
private const val TOPIC_SUFFIX = " - topic"
private const val UNKNOWN_TITLE = "Unknown title"
private const val UNKNOWN_ARTIST = "Unknown artist"
private const val UNKNOWN_ALBUM = "Unknown album"
private const val UNKNOWN_GENRE = "Unknown genre"
private const val UNKNOWN_FOLDER = "Unknown folder"
private val LEADING_ARTICLE = Regex("""^(the|a|an)\s+""")
private val YOUTUBE_ID = Regex("""[A-Za-z0-9_-]{11}""")
private val STREAM_ID = Regex("""stream-\d+""", RegexOption.IGNORE_CASE)
private val COPY_ID = Regex("""copy_[0-9a-fA-F][0-9a-fA-F-]*""", RegexOption.IGNORE_CASE)

/** Album order: tagged tracks by disc and number, untagged last, then file name. */
val LocalTrackOrder.localAlbumOrder: Comparator<LocalSong>
    get() =
        compareBy<LocalSong> { it.trackNumber <= 0 }
            .thenBy(LocalSong::discNumber)
            .thenBy(LocalSong::trackNumber)
            .thenComparator { a, b -> compareNatural(a.fileName.ifEmpty { a.title }, b.fileName.ifEmpty { b.title }) }
