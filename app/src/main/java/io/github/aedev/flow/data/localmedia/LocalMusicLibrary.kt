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
    /** Carried to every copy, so the copies share what [item] and [metadata] say. */
    private val facts: LocalSongFacts = LocalSongFacts(item, metadata),
) {
    // A copy given another file or other tags works its own facts out.
    private val known: LocalSongFacts =
        if (facts.item === item && facts.metadata === metadata) facts else LocalSongFacts(item, metadata)

    val title: String get() = known.title

    /** The player's track, made once per song so building a queue of thousands only collects them. */
    val track: MusicTrack get() = known.track

    /** The identifier hidden from the title, for the file-inspect sheet only. */
    val rawIdentifier: String? get() = known.rawIdentifier

    /** The credited artists in order, as the file spells them: a list, never a joined string. */
    val credits: List<String> get() = known.credits

    /** The class of the first credit's source; null when nothing credits an artist. */
    val artistSource: LocalArtistSource? get() = known.artistSource

    /** Each credited artist's identity, in credit order. */
    val creditKeys: List<String> get() = known.creditKeys

    /** Each credit's identity, one for one with [credits]. */
    internal val creditKeyList: List<String> get() = known.creditKeyList

    val albumArtist: String get() = known.albumArtist

    internal val albumArtistKey: String? get() = known.albumArtistKey

    // What this copy works out from [names], kept in plain fields rather than lazy delegates: a
    // library holds one copy per song, and a delegate costs two objects. Two threads may both work
    // a value out; they get the same one.
    @Volatile private var displayArtistCache: String? = null

    @Volatile private var effectiveArtistCache: String? = null

    @Volatile private var artworkCache: LocalArtwork? = null

    @Volatile private var displaySubtitleCache: String? = null

    /** What the track row shows: every credited artist, each in the library's one spelling. */
    val displayArtist: String
        get() =
            displayArtistCache ?: run {
                val keys = known.creditKeyList
                val shown = credits.mapIndexed { i, credit -> names.display(keys[i], localCreditName(credit)) }.distinct()
                // One credit is the common case: show the library's own string rather than a copy of it.
                (shown.singleOrNull() ?: shown.joinToString(CREDIT_SEPARATOR))
                    .ifEmpty { albumArtistKey?.let { names.display(it, localCreditName(albumArtist)) }.orEmpty() }
                    .ifEmpty { UNKNOWN_ARTIST }
            }.also { displayArtistCache = it }

    /** The artist an album groups under: its album artist, otherwise the first credited artist. */
    val effectiveArtist: String
        get() =
            effectiveArtistCache ?: (
                albumArtistKey?.let { names.display(it, localCreditName(albumArtist)) }
                    ?: credits.firstOrNull()?.let { names.display(known.creditKeyList.first(), localCreditName(it)) }
                    ?: UNKNOWN_ARTIST
            ).also { effectiveArtistCache = it }

    /** The album artist when tagged, else the first credited artist; never a joined credit or a folder. */
    val artistKey: String get() = known.artistKey

    /** Every artist page this song is listed on: its album artist and each credited artist. */
    val artistKeys: List<String> get() = known.artistKeys

    /** The whole credit as one comparable value, to tell a featured credit from the album's own artist. */
    val displayArtistKey: String get() = known.displayArtistKey

    val album: String get() = known.album

    val albumKey: String get() = joinedAlbumKey ?: known.ownAlbumKey

    /** The album this song's own tags and folder name, before any join. */
    internal val ownAlbumKey: String get() = known.ownAlbumKey

    internal val albumPlace: Pair<String, String> get() = known.albumPlace

    /**
     * This song as a library files it, in one copy: spelled by [names], joined to [joinedKey] when
     * the library joins it, and with [cover] when its album shares one.
     */
    internal fun filed(
        names: LocalNames,
        joinedKey: String?,
        cover: LocalArtwork?,
    ): LocalSong {
        val joined = joinedKey ?: joinedAlbumKey
        val artwork = if (cover != null && known.sharesAlbumArtwork(joined)) cover else albumArtwork
        return copy(names = names, joinedAlbumKey = joined, albumArtwork = artwork)
    }

    /**
     * Whether this song's album is a real one its tracks can share a cover for: tagged with an album
     * artist, joined to its folder-mates' album, or tagged with an album that isn't MediaStore's
     * folder-name stand-in for untagged songs (#807).
     */
    internal val sharesAlbumArtwork: Boolean get() = known.sharesAlbumArtwork(joinedAlbumKey)

    /** The cover this song's rows load: its album's when it shares one, else its own file's. */
    val artwork: LocalArtwork?
        get() = artworkCache ?: (albumArtwork ?: LocalArtwork.ofSong(this))?.also { artworkCache = it }

    val genre: String get() = known.genre

    val genreKey: String get() = known.genreKey

    val discNumber: Int get() = known.discNumber

    val trackNumber: Int get() = known.trackNumber

    val year: Int? get() = metadata.year

    val container: LocalAudioContainer get() = known.container

    val folderKey: String get() = known.folderKey

    val fileName: String get() = item.fileName

    val artworkUri: String? get() = item.artworkUri

    val durationMs: Long get() = item.durationMs

    val titleKey: String get() = known.titleKey

    /** One line when artist and album are the same text; otherwise the two distinct lines joined. */
    val displaySubtitle: String
        get() = displaySubtitleCache ?: localDisplaySubtitle(displayArtist, album).also { displaySubtitleCache = it }

    val sortKey: String get() = known.sortKey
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

    val sortKey: String by lazy { localSortKey(name) }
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

    val sortKey: String by lazy { localSortKey(name) }
}

@Immutable
data class LocalFolder(
    val key: String,
    val name: String,
    val songs: List<LocalSong>,
) {
    val songCount: Int get() = songs.size

    val sortKey: String by lazy { localSortKey(name) }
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
    val joinedAlbumSongs: Int by lazy { songs.count { it.albumKey != it.ownAlbumKey } }

    /** Every searchable field folded once, built on first search off the main thread. */
    val searchIndex: LocalSearchIndex by lazy { LocalSearchIndex.of(this) }

    /** Every song by the id of its file, worked out once however many rows look songs up by id. */
    val songsById: Map<Long, LocalSong> by lazy { songs.associateBy { it.item.id } }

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
        ): LocalMusicLibrary {
            val keys = LocalKeys()
            val songs =
                items.filterNot(LocalMediaItem::isVideo).map {
                    val tags = metadata(it)
                    LocalSong(it, tags, facts = LocalSongFacts(it, tags, keys))
                }
            return fromSongs(songs, pinnedNames)
        }

        fun fromSongs(
            input: List<LocalSong>,
            pinnedNames: Map<String, String> = emptyMap(),
        ): LocalMusicLibrary = LocalLibraryBuild.build(input, pinnedNames)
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
    val isRaw = candidates.map(::isRawLocalIdentifier)
    val raw = candidates.indices.firstOrNull { isRaw[it] }?.let(candidates::get)
    val title = candidates.indices.firstOrNull { !isRaw[it] }?.let(candidates::get)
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

private const val DISK_TRACK_BASE = 1_000
private const val CREDIT_SEPARATOR = ", "
internal const val CREDIT_KEY_SEPARATOR = "\u0001"
private const val UNKNOWN_TITLE = "Unknown title"
internal const val UNKNOWN_ARTIST = "Unknown artist"
internal const val UNKNOWN_ALBUM = "Unknown album"
internal const val UNKNOWN_GENRE = "Unknown genre"
internal const val UNKNOWN_FOLDER = "Unknown folder"
internal val UNKNOWN_ARTIST_KEY = localArtistKey(UNKNOWN_ARTIST)

/** Album order: tagged tracks by disc and number, untagged last, then file name. */
val LocalTrackOrder.localAlbumOrder: Comparator<LocalSong>
    get() =
        compareBy<LocalSong> { it.trackNumber <= 0 }
            .thenBy(LocalSong::discNumber)
            .thenBy(LocalSong::trackNumber)
            .thenComparator { a, b -> compareNatural(a.fileName.ifEmpty { a.title }, b.fileName.ifEmpty { b.title }) }
