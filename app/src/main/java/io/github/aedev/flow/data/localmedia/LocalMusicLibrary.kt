package io.github.aedev.flow.data.localmedia

import androidx.compose.runtime.Immutable
import io.github.aedev.flow.data.music.model.MusicTrack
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
    /** The credited artists in order when the file keeps them apart; empty for one artist tag. */
    val credits: List<String> = emptyList(),
    /** Where the artist was read; null for a plain artist tag. */
    val artistSource: LocalArtistSource? = null,
)

/**
 * The one spelling each artist shows in, chosen once per library from every spelling its rows
 * carry (see [chooseLocalName]). Held by identity: every song of one library shares one instance.
 */
class LocalNames(
    private val choices: Map<String, LocalNameChoice>,
) {
    fun display(
        key: String,
        fallback: String,
    ): String = choices[key]?.name ?: fallback

    fun choice(key: String): LocalNameChoice? = choices[key]

    /** Artists with more than one spelling or source, for the name conflicts page. */
    val conflicts: List<LocalNameChoice> by lazy {
        choices.values.filter(LocalNameChoice::isConflict).sortedWith(compareBy({ it.source.ordinal }, { localSortKey(it.name) }))
    }

    companion object {
        /** Every name as its own row spells it. */
        val Raw = LocalNames(emptyMap())
    }
}

/**
 * One device song with the identities the local library groups by. [item] is kept for playback,
 * sharing, deleting and inspecting, so this layer never replaces the file model.
 */
@Immutable
data class LocalSong(
    val item: LocalMediaItem,
    val metadata: LocalSongMetadata = LocalSongMetadata(),
    val names: LocalNames = LocalNames.Raw,
    /** Set by the library when this track lacks the album artist its folder-mates on the same album carry. */
    private val joinedAlbumKey: String? = null,
    /** Set by the library when this track shares its album's cover. */
    private val albumArtwork: LocalArtwork? = null,
) {
    val title: String by lazy { localSongTitle(item).title }

    /** The player's track, made once per song so building a queue of thousands only collects them. */
    val track: MusicTrack by lazy { item.toMusicTrack(title) }

    /** The identifier hidden from the title, for the file-inspect sheet only. */
    val rawIdentifier: String? by lazy { localSongTitle(item).rawIdentifier }

    /** The credited artists in order, as the file spells them: a list, never a joined string. */
    val credits: List<String> by lazy {
        metadata.credits
            .map(String::trim)
            .filter(String::isNotEmpty)
            .ifEmpty { listOfNotNull(item.artist.trim().takeIf(String::isNotEmpty)) }
    }

    /** The class of the first credit's source; null when nothing credits an artist. */
    val artistSource: LocalArtistSource? by lazy {
        credits.firstOrNull()?.let { classifyLocalArtist(it, metadata.artistSource ?: LocalArtistSource.TAG) }
    }

    /** Each credited artist's identity, in credit order. */
    val creditKeys: List<String> by lazy { credits.map(::localArtistKey).distinct() }

    val albumArtist: String by lazy { metadata.albumArtist.trim() }

    private val albumArtistKey: String? by lazy { albumArtist.takeIf(String::isNotEmpty)?.let(::localArtistKey) }

    /** What the track row shows: every credited artist, each in the library's one spelling. */
    val displayArtist: String by lazy {
        credits
            .map { names.display(localArtistKey(it), localCreditName(it)) }
            .distinct()
            .joinToString(CREDIT_SEPARATOR)
            .ifEmpty { albumArtistKey?.let { names.display(it, localCreditName(albumArtist)) }.orEmpty() }
            .ifEmpty { UNKNOWN_ARTIST }
    }

    /** The artist an album groups under: its album artist, otherwise the first credited artist. */
    val effectiveArtist: String by lazy {
        albumArtistKey?.let { names.display(it, localCreditName(albumArtist)) }
            ?: credits.firstOrNull()?.let { names.display(localArtistKey(it), localCreditName(it)) }
            ?: UNKNOWN_ARTIST
    }

    /** The album artist when tagged, else the first credited artist; never a joined credit or a folder. */
    val artistKey: String by lazy { albumArtistKey ?: creditKeys.firstOrNull() ?: UNKNOWN_ARTIST_KEY }

    /** Every artist page this song is listed on: its album artist and each credited artist. */
    val artistKeys: List<String> by lazy { (listOfNotNull(albumArtistKey) + creditKeys).distinct().ifEmpty { listOf(UNKNOWN_ARTIST_KEY) } }

    /** The whole credit as one comparable value, to tell a featured credit from the album's own artist. */
    val displayArtistKey: String by lazy { creditKeys.joinToString(CREDIT_KEY_SEPARATOR).ifEmpty { artistKey } }

    val album: String by lazy { item.album.trim().ifEmpty { UNKNOWN_ALBUM } }

    val albumKey: String by lazy { joinedAlbumKey ?: localAlbumIdentity(albumArtist, item.album, folderKey) }

    /** This song filed under the album [key], when the library joins it to its folder-mates' album. */
    internal fun joinedTo(key: String): LocalSong = copy(joinedAlbumKey = key)

    /**
     * Whether this song's album is a real one its tracks can share a cover for: tagged with an album
     * artist, joined to its folder-mates' album, or tagged with an album that isn't MediaStore's
     * folder-name stand-in for untagged songs (#807).
     */
    internal val sharesAlbumArtwork: Boolean by lazy {
        val album = item.album.trim()
        albumArtist.isNotEmpty() || joinedAlbumKey != null ||
            (album.isNotEmpty() && !album.equals(item.folderName.trim(), ignoreCase = true))
    }

    /** This song with its album's cover, when it shares one. */
    internal fun withAlbumArtwork(artwork: LocalArtwork?): LocalSong =
        if (artwork != null &&
            sharesAlbumArtwork
        ) {
            copy(albumArtwork = artwork)
        } else {
            this
        }

    /** The cover this song's rows load: its album's when it shares one, else its own file's. */
    val artwork: LocalArtwork? by lazy { albumArtwork ?: LocalArtwork.ofSong(this) }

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

@Immutable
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

    /** The artist tile's cover: its first song's, which is usually that song's album cover. */
    val artwork: LocalArtwork? by lazy { songs.firstNotNullOfOrNull(LocalSong::artwork) }
}

@Immutable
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

    /** One cover for the whole album, keyed by the album so every row of it shares the decode. */
    val artwork: LocalArtwork? by lazy { LocalArtwork.ofAlbum(key, songs) }

    val isCompilation: Boolean
        get() = songs.mapTo(LinkedHashSet()) { it.creditKeys.firstOrNull() }.size > 1 && songs.any { it.albumArtist.isNotBlank() }

    val sortKey: String by lazy { localSortKey(title) }
}

@Immutable
data class LocalGenre(
    val key: String,
    val name: String,
    val songs: List<LocalSong>,
) {
    val songCount: Int get() = songs.size
}

@Immutable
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
    val names: LocalNames = LocalNames.Raw,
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

    /** How many songs take their artist from each class of source; null counts songs no source names. */
    val artistSourceCounts: Map<LocalArtistSource?, Int> by lazy { songs.groupingBy(LocalSong::artistSource).eachCount() }

    /** Songs whose file keeps several credited artists apart, read as a list instead of one run-together name. */
    val multiCreditSongs: Int by lazy { songs.count { it.credits.size > 1 } }

    /** Songs filed under an album its folder-mates name, because their own album artist tag is missing. */
    val joinedAlbumSongs: Int by lazy { songs.count { it.albumKey != localAlbumIdentity(it.albumArtist, it.item.album, it.folderKey) } }

    /** Every searchable field folded once, built on first search off the main thread. */
    val searchIndex: LocalSearchIndex by lazy { LocalSearchIndex.of(this) }

    private val songsById: Map<Long, LocalSong> by lazy { songs.associateBy { it.item.id } }

    /** The cover a row for the device file [id] loads, shared with its album where it can be. */
    fun artworkOf(id: Long): LocalArtwork? = songsById[id]?.artwork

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
            pinnedNames: Map<String, String> = emptyMap(),
            metadata: (LocalMediaItem) -> LocalSongMetadata = ::localSongMetadata,
        ): LocalMusicLibrary = fromSongs(items.filterNot(LocalMediaItem::isVideo).map { LocalSong(it, metadata(it)) }, pinnedNames)

        fun fromSongs(
            input: List<LocalSong>,
            pinnedNames: Map<String, String> = emptyMap(),
        ): LocalMusicLibrary {
            val raw = input.filter { !it.item.isVideo }
            val names = localNames(raw, pinnedNames)
            val joined = albumJoins(raw)
            val named = raw.map { song -> song.copy(names = names).let { named -> joined[song.item.id]?.let(named::joinedTo) ?: named } }
            val albumArtwork =
                named
                    .groupBy(LocalSong::albumKey)
                    .mapValues { (key, albumSongs) -> LocalArtwork.ofAlbum(key, albumSongs.sortedWith(LocalTrackOrder.localAlbumOrder)) }
            val songs = named.map { it.withAlbumArtwork(albumArtwork[it.albumKey]) }
            val albums =
                songs
                    .groupBy(LocalSong::albumKey)
                    .map { (key, albumSongs) ->
                        val ordered = albumSongs.sortedWith(LocalTrackOrder.localAlbumOrder)
                        val artist = albumArtistOf(ordered)
                        LocalAlbum(
                            key = key,
                            title = ordered.first().album,
                            artist = artist.effectiveArtist,
                            artistKey = artist.artistKey,
                            year = ordered.mapNotNull(LocalSong::year).minOrNull(),
                            songs = ordered,
                        )
                    }.sortedWith(compareBy(LocalAlbum::sortKey, LocalAlbum::title))
            val artistSongs =
                buildMap<String, MutableList<LocalSong>> {
                    songs.forEach { song -> song.artistKeys.forEach { key -> getOrPut(key, ::mutableListOf).add(song) } }
                }
            val artists =
                artistSongs
                    .map { (key, artistTracks) ->
                        LocalArtist(
                            key = key,
                            name = names.display(key, if (key == UNKNOWN_ARTIST_KEY) UNKNOWN_ARTIST else key),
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
                names = names,
            )
        }

        /**
         * The artist an album is listed under: its album artist when tagged, else the first credited
         * artist most of its tracks share, so "#RICHAXXHAITIAN" sits under Mach Hommy however many
         * guests each track credits. With no majority, its first track's artist.
         */
        private fun albumArtistOf(ordered: List<LocalSong>): LocalSong {
            val first = ordered.first()
            if (first.albumArtist.isNotEmpty()) return first
            val leading = ordered.groupBy { it.creditKeys.firstOrNull() }.maxByOrNull { it.value.size } ?: return first
            return leading.value.takeIf { it.size * 2 > ordered.size }?.first() ?: first
        }

        /**
         * A track with no album artist joins the album its folder-mates name, when every tagged track
         * of that album in that folder agrees on one album artist, so one missing tag never splits it.
         */
        private fun albumJoins(songs: List<LocalSong>): Map<Long, String> {
            fun place(song: LocalSong) = localNameKey(song.item.album) to localFolderIdentity(song.folderKey)
            val tagged =
                songs
                    .filter { it.albumArtist.isNotEmpty() && it.item.album.isNotBlank() }
                    .groupBy(::place)
                    .mapValues { (_, same) -> same.mapTo(HashSet()) { it.albumKey } }
            return songs
                .filter { it.albumArtist.isEmpty() && it.item.album.isNotBlank() }
                .mapNotNull { song -> tagged[place(song)]?.singleOrNull()?.let { song.item.id to it } }
                .toMap()
        }

        /** Every artist spelling in [songs], one choice per identity. */
        private fun localNames(
            songs: List<LocalSong>,
            pinned: Map<String, String>,
        ): LocalNames {
            val seen = HashMap<String, MutableList<LocalNameCandidate>>()

            fun add(
                raw: String,
                source: LocalArtistSource,
            ) {
                seen.getOrPut(localArtistKey(raw), ::mutableListOf) += LocalNameCandidate(localCreditName(raw), source, rows = 1)
            }
            songs.forEach { song ->
                if (song.albumArtist.isNotEmpty()) add(song.albumArtist, LocalArtistSource.ALBUM_ARTIST)
                val source = song.metadata.artistSource ?: LocalArtistSource.TAG
                song.credits.forEach { add(it, classifyLocalArtist(it, source)) }
            }
            return LocalNames(seen.mapValues { (key, candidates) -> chooseLocalName(key, candidates, pinned[key]) })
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
    val stem = withoutAudioExtension(item.fileName)
    val parsed = stem.substringAfter(" - ", "").trim().takeIf(String::isNotEmpty)
    val candidates = listOf(embedded, parsed, stem).filterNotNull().filter(String::isNotEmpty)
    val raw = candidates.firstOrNull(::isRawLocalIdentifier)
    val title = candidates.firstOrNull { !isRawLocalIdentifier(it) }
    val fallback = localTrackNumber(item).takeIf { it > 0 }?.let { "Track $it" } ?: UNKNOWN_TITLE
    return LocalSongTitle(title ?: fallback, raw)
}

fun localIdentityKey(value: String): String = value.foldForSearch().trim()

fun localTitleKey(value: String): String = localSortKey(value)

fun localDisplaySubtitle(
    artist: String,
    album: String,
): String {
    val artistText = artist.trim().ifEmpty { UNKNOWN_ARTIST }
    val albumText = album.trim().ifEmpty { UNKNOWN_ALBUM }
    return if (localNameKey(artistText) == localNameKey(albumText)) artistText else "$artistText • $albumText"
}

/** The tag fields the file list already holds for one item. */
fun localSongMetadata(item: LocalMediaItem): LocalSongMetadata =
    LocalSongMetadata(
        albumArtist = item.albumArtist,
        genre = item.genre,
        year = item.year,
        discNumber = item.discNumber.takeIf { it > 0 },
        trackNumber = item.trackNumber.takeIf { it > 0 },
        credits = item.credits,
        artistSource = item.artistSource,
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

internal val LocalArtist.sortKey: String get() = localSortKey(name)

private const val DISK_TRACK_BASE = 1_000
private const val CREDIT_SEPARATOR = ", "
private const val CREDIT_KEY_SEPARATOR = "\u0001"
private const val UNKNOWN_TITLE = "Unknown title"
private const val UNKNOWN_ARTIST = "Unknown artist"
private const val UNKNOWN_ALBUM = "Unknown album"
private const val UNKNOWN_GENRE = "Unknown genre"
private const val UNKNOWN_FOLDER = "Unknown folder"
private val UNKNOWN_ARTIST_KEY = localArtistKey(UNKNOWN_ARTIST)

/** Album order: tagged tracks by disc and number, untagged last, then file name. */
val LocalTrackOrder.localAlbumOrder: Comparator<LocalSong>
    get() =
        compareBy<LocalSong> { it.trackNumber <= 0 }
            .thenBy(LocalSong::discNumber)
            .thenBy(LocalSong::trackNumber)
            .thenComparator { a, b -> compareNatural(a.fileName.ifEmpty { a.title }, b.fileName.ifEmpty { b.title }) }
