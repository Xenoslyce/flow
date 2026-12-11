package io.github.aedev.flow.data.localmedia

import androidx.compose.runtime.Immutable
import io.github.aedev.flow.utils.foldForSearch
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest

/** The one artist or album shown above the grouped search sections. */
sealed interface LocalSearchTopResult {
    data class Artist(
        val artist: LocalArtist,
    ) : LocalSearchTopResult

    data class Album(
        val album: LocalAlbum,
    ) : LocalSearchTopResult
}

/** The grouped sections, each shown up to [cap] rows until the viewer asks to see all of it. */
enum class LocalSearchGroup(
    val cap: Int,
) {
    ARTISTS(cap = 5),
    ALBUMS(cap = 5),
    SONGS(cap = 20),
}

/** Grouped local results, ranked in full, in the order the search surface renders them. */
@Immutable
data class LocalMusicSearchResults(
    val query: String,
    val topResult: LocalSearchTopResult?,
    val artists: List<LocalArtist>,
    val albums: List<LocalAlbum>,
    val songs: List<LocalSong>,
) {
    val isEmpty: Boolean get() = topResult == null && artists.isEmpty() && albums.isEmpty() && songs.isEmpty()

    fun total(group: LocalSearchGroup): Int =
        when (group) {
            LocalSearchGroup.ARTISTS -> artists.size
            LocalSearchGroup.ALBUMS -> albums.size
            LocalSearchGroup.SONGS -> songs.size
        }

    /** Whether [group] holds more rows than its cap, so it offers See all. */
    fun hasMore(group: LocalSearchGroup): Boolean = total(group) > group.cap

    fun shownArtists(expanded: Boolean): List<LocalArtist> = if (expanded) artists else artists.take(LocalSearchGroup.ARTISTS.cap)

    fun shownAlbums(expanded: Boolean): List<LocalAlbum> = if (expanded) albums else albums.take(LocalSearchGroup.ALBUMS.cap)

    fun shownSongs(expanded: Boolean): List<LocalSong> = if (expanded) songs else songs.take(LocalSearchGroup.SONGS.cap)

    companion object {
        fun none(query: String) = LocalMusicSearchResults(query, null, emptyList(), emptyList(), emptyList())
    }
}

/** Which of the four states a search surface shows, plus idle when nothing is typed. */
enum class LocalSearchPhase { IDLE, LOADING, EMPTY, POPULATED, ERROR }

/** The latest finished search: the query it answered and its results; null results while none has finished. */
@Immutable
data class LocalSearchState(
    val query: String = "",
    val results: LocalMusicSearchResults? = null,
) {
    /**
     * The state to show while the viewer has [typed] a query. Results for an older query stay up
     * while a newer one runs, so typing never flashes a spinner over rows already showing.
     */
    fun phase(
        typed: String,
        libraryFailed: Boolean,
    ): LocalSearchPhase {
        val shown = results
        return when {
            typed.isBlank() -> LocalSearchPhase.IDLE
            libraryFailed -> LocalSearchPhase.ERROR
            shown == null -> LocalSearchPhase.LOADING
            query != typed.trim() && shown.isEmpty -> LocalSearchPhase.LOADING
            shown.isEmpty -> LocalSearchPhase.EMPTY
            else -> LocalSearchPhase.POPULATED
        }
    }
}

/**
 * The one local search path both search surfaces use. The query settles for [debounceMs] (a
 * cleared query settles at once), repeats are dropped, and each new query or library cancels the
 * search still running. Collect it with `flowOn(Dispatchers.Default)` so matching never runs on
 * the main thread.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
fun localSearchStates(
    libraries: Flow<LocalMusicLibrary>,
    queries: Flow<String>,
    debounceMs: Long,
): Flow<LocalSearchState> {
    val settled =
        queries
            .map(String::trim)
            .distinctUntilChanged()
            .debounce { query -> if (query.isEmpty()) 0L else debounceMs }
    return combine(libraries.distinctUntilChanged { old, new -> old === new }, settled, ::Pair)
        .mapLatest { (library, query) ->
            if (query.isEmpty()) LocalSearchState() else LocalSearchState(query, searchLocalMusic(library, query))
        }
}

/**
 * Searches artists, albums and songs with one accent- and case-insensitive match over text folded
 * once per library ([LocalSearchIndex]). Ranking, best first:
 * - rank: exact, then prefix, then word prefix, then substring, best over the row's fields. A
 *   query of several words that no single field holds still matches, last, when every word is in
 *   one of the row's fields ("queen bohemian")
 * - songs: then album year (oldest first, undated last), then title. Device songs keep no play
 *   count, so year and title are the tie-breaks
 * - albums: then year, then title
 * - artists: then name
 *
 * Every section is ranked in full; [LocalSearchGroup] caps what shows until See all.
 */
fun searchLocalMusic(
    library: LocalMusicLibrary,
    query: String,
): LocalMusicSearchResults {
    val needle = normalizeLocalQuery(query)
    if (needle.isEmpty()) return LocalMusicSearchResults.none(query)
    val index = library.searchIndex

    val words =
        needle
            .split(WHITESPACE)
            .filter(String::isNotEmpty)
            .takeIf { it.size > 1 }
            .orEmpty()
    val artists = index.artists.ranked(needle, words)
    val albums = index.albums.ranked(needle, words)
    val songs = index.songs.ranked(needle, words)
    val artistOrder = compareBy<LocalSearchHit<LocalArtist>> { it.rank }.thenBy { it.value.sortKey }.thenBy { it.value.name }
    val albumOrder =
        compareBy<LocalSearchHit<LocalAlbum>> { it.rank }
            .thenBy { it.value.year ?: Int.MAX_VALUE }
            .thenBy { it.value.sortKey }
            .thenBy { it.value.title }
    val songOrder =
        compareBy<LocalSearchHit<LocalSong>> { it.rank }
            .thenBy { index.albumYear(it.value.albumKey) ?: Int.MAX_VALUE }
            .thenBy { it.value.sortKey }
            .thenBy { it.value.title }
    // Album titles can qualify an artist for the Artists section, but the top result compares the
    // entity's own name so an album query does not make its artist outrank the album.
    val topArtist =
        artists
            .filter { it.ownRank != null }
            .minWithOrNull(compareBy<LocalSearchHit<LocalArtist>> { it.ownRank }.thenBy { it.value.sortKey })
    val topAlbum = albums.minWithOrNull(albumOrder)
    return LocalMusicSearchResults(
        query = query,
        topResult = bestTopResult(topArtist, topAlbum),
        artists = artists.sortedWith(artistOrder).map { it.value },
        albums = albums.sortedWith(albumOrder).map { it.value },
        songs = songs.sortedWith(songOrder).map { it.value },
    )
}

/**
 * The best match rank of [needle] among [candidates]: 0 exact, 1 prefix, 2 word prefix, 3 substring.
 * Null when no candidate holds the query.
 */
fun localMatchRank(
    needle: String,
    candidates: List<String>,
): Int? {
    val normalized = normalizeLocalQuery(needle)
    if (normalized.isEmpty()) return null
    return candidates.minOfOrNull { localFoldedRank(normalized, foldSearchField(it)) ?: Int.MAX_VALUE }?.takeIf { it != Int.MAX_VALUE }
}

/** The normalized query used by [localMatchRank] and [searchLocalMusic]. */
fun normalizeLocalQuery(query: String): String = query.localSearchFold()

/**
 * Every searchable field of a library, folded once when the library is built instead of on each
 * keystroke. Reading a row's display text here also settles it before any row is drawn.
 */
class LocalSearchIndex internal constructor(
    internal val artists: List<LocalSearchEntry<LocalArtist>>,
    internal val albums: List<LocalSearchEntry<LocalAlbum>>,
    internal val songs: List<LocalSearchEntry<LocalSong>>,
    private val albumYears: Map<String, Int?>,
) {
    internal fun albumYear(key: String): Int? = albumYears[key]

    companion object {
        internal fun of(library: LocalMusicLibrary): LocalSearchIndex =
            LocalSearchIndex(
                artists =
                    library.artists.map { artist ->
                        val albumTitles = library.albumsByArtist(artist.key).map(LocalAlbum::title)
                        LocalSearchEntry(artist, (listOf(artist.name) + albumTitles).map(::foldSearchField), ownFields = 1)
                    },
                albums =
                    library.albums.map { album ->
                        LocalSearchEntry(album, listOf(album.title, album.artist).map(::foldSearchField), ownFields = 2)
                    },
                songs =
                    library.songs.map { song ->
                        val fields = listOf(song.title, song.displayArtist, song.albumArtist, song.album, song.genre, song.fileName)
                        LocalSearchEntry(song, fields.map(::foldSearchField), ownFields = fields.size)
                    },
                albumYears = library.albums.associate { it.key to it.year },
            )
    }
}

/** One row's folded fields; the first [ownFields] name the row itself, the rest only qualify it. */
internal class LocalSearchEntry<T>(
    val value: T,
    val fields: List<String>,
    val ownFields: Int,
)

private class LocalSearchHit<T>(
    val value: T,
    val rank: Int,
    val ownRank: Int?,
)

/** Each entry's best rank for [needle]; [words] (two or more, else empty) can still match it across fields, ranked last. */
private fun <T> List<LocalSearchEntry<T>>.ranked(
    needle: String,
    words: List<String>,
): List<LocalSearchHit<T>> =
    mapNotNull { entry ->
        var best = Int.MAX_VALUE
        var own = Int.MAX_VALUE
        entry.fields.forEachIndexed { field, text ->
            val rank = localFoldedRank(needle, text) ?: return@forEachIndexed
            if (rank < best) best = rank
            if (field < entry.ownFields && rank < own) own = rank
        }
        when {
            best != Int.MAX_VALUE -> {
                LocalSearchHit(entry.value, best, own.takeIf { it != Int.MAX_VALUE })
            }

            words.isNotEmpty() && words.all { word -> entry.fields.any { it.contains(word) } } -> {
                LocalSearchHit(entry.value, RANK_ALL_WORDS, ownRank = null)
            }

            else -> {
                null
            }
        }
    }

/**
 * [needle] against one folded field: 0 exact, 1 prefix, 2 at the start of a later word, 3 anywhere
 * else, null when absent. Looks for each occurrence in place instead of splitting the field.
 */
internal fun localFoldedRank(
    needle: String,
    field: String,
): Int? {
    if (field.isEmpty()) return null
    if (field == needle) return RANK_EXACT
    var index = field.indexOf(needle)
    if (index < 0) return null
    if (index == 0) return RANK_PREFIX
    while (index > 0) {
        if (field[index - 1].isSearchSeparator()) return RANK_WORD_PREFIX
        index = field.indexOf(needle, index + 1)
    }
    return RANK_SUBSTRING
}

private fun foldSearchField(text: String): String = text.localSearchFold()

/**
 * [foldForSearch], with a stylized dollar sign read as the s it stands for, on both the query and
 * the fields, so "asap" finds "A$AP Rocky" and "kesha" finds "Ke$ha". Search only: song and
 * artist keys keep [foldForSearch] as it is.
 */
private fun String.localSearchFold(): String = foldForSearch().replace('$', 's').trim()

private fun Char.isSearchSeparator(): Boolean = isWhitespace() || this in SEARCH_SEPARATORS

private fun bestTopResult(
    artist: LocalSearchHit<LocalArtist>?,
    album: LocalSearchHit<LocalAlbum>?,
): LocalSearchTopResult? {
    val artistRank = artist?.ownRank
    return when {
        artist == null && album == null -> null
        album == null -> artist?.let { LocalSearchTopResult.Artist(it.value) }
        artist == null || artistRank == null -> LocalSearchTopResult.Album(album.value)
        artistRank <= album.rank -> LocalSearchTopResult.Artist(artist.value)
        else -> LocalSearchTopResult.Album(album.value)
    }
}

private const val RANK_EXACT = 0
private const val RANK_PREFIX = 1
private const val RANK_WORD_PREFIX = 2
private const val RANK_SUBSTRING = 3
private const val RANK_ALL_WORDS = 4
private val WHITESPACE = Regex("\\s+")
private const val SEARCH_SEPARATORS = "-_/.,:;!?()[]{}"
