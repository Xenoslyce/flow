package io.github.aedev.flow.data.localmedia

import io.github.aedev.flow.utils.foldForSearch

/** The one artist or album shown above the grouped search sections. */
sealed interface LocalSearchTopResult {
    data class Artist(
        val artist: LocalArtist,
    ) : LocalSearchTopResult

    data class Album(
        val album: LocalAlbum,
    ) : LocalSearchTopResult
}

/** Grouped local results, in the order the search surface renders them. */
data class LocalMusicSearchResults(
    val query: String,
    val topResult: LocalSearchTopResult?,
    val artists: List<LocalArtist>,
    val albums: List<LocalAlbum>,
    val songs: List<LocalSong>,
) {
    val isEmpty: Boolean get() = topResult == null && artists.isEmpty() && albums.isEmpty() && songs.isEmpty()
}

/**
 * Searches artists, albums and songs with one accent- and case-insensitive match. Rank is exact
 * name, prefix, word prefix, then substring. Ties use album year then title; artists use title.
 */
fun searchLocalMusic(
    library: LocalMusicLibrary,
    query: String,
): LocalMusicSearchResults {
    val needle = normalizeLocalQuery(query)
    if (needle.isEmpty()) return LocalMusicSearchResults(query, null, emptyList(), emptyList(), emptyList())

    val rankedArtists =
        library.artists
            .mapNotNull { artist ->
                val albumTitles = library.albumsByArtist(artist.key).map(LocalAlbum::title)
                localMatchRank(needle, listOf(artist.name) + albumTitles)?.let { artist to it }
            }.sortedWith(
                compareBy<Pair<LocalArtist, Int>> { it.second }
                    .thenBy { localSortKey(it.first.name) }
                    .thenBy { it.first.name },
            )
    val rankedAlbums =
        library.albums
            .mapNotNull { album ->
                localMatchRank(needle, listOf(album.title, album.artist))?.let { album to it }
            }.sortedWith(
                compareBy<Pair<LocalAlbum, Int>> { it.second }
                    .thenBy { it.first.year ?: Int.MAX_VALUE }
                    .thenBy { it.first.sortKey }
                    .thenBy { it.first.title },
            )
    val yearByAlbum = library.albums.associate { it.key to it.year }
    val rankedSongs =
        library.songs
            .mapNotNull { song ->
                localMatchRank(
                    needle,
                    listOf(song.title, song.displayArtist, song.albumArtist, song.album, song.genre, song.fileName),
                )?.let { song to it }
            }.sortedWith(
                compareBy<Pair<LocalSong, Int>> { it.second }
                    .thenBy { yearByAlbum[it.first.albumKey] ?: Int.MAX_VALUE }
                    .thenBy { it.first.sortKey }
                    .thenBy { it.first.title },
            )
    val artists = rankedArtists.map { it.first }
    val albums = rankedAlbums.map { it.first }
    // Album titles can qualify an artist for the Artists section, but the top result compares the
    // entity's own name so an album query does not make its artist outrank the album.
    val topArtist =
        library.artists
            .mapNotNull { artist -> localMatchRank(needle, listOf(artist.name))?.let { artist to it } }
            .minWithOrNull(compareBy<Pair<LocalArtist, Int>> { it.second }.thenBy { localSortKey(it.first.name) })
    val topAlbum =
        library.albums
            .mapNotNull { album -> localMatchRank(needle, listOf(album.title, album.artist))?.let { album to it } }
            .minWithOrNull(
                compareBy<Pair<LocalAlbum, Int>> { it.second }
                    .thenBy { it.first.year ?: Int.MAX_VALUE }
                    .thenBy { it.first.sortKey },
            )
    val top = bestTopResult(topArtist, topAlbum)
    return LocalMusicSearchResults(
        query = query,
        topResult = top,
        artists = artists,
        albums = albums,
        songs = rankedSongs.map { it.first },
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
    return candidates
        .asSequence()
        .map { it.foldForSearch().trim() }
        .filter(String::isNotEmpty)
        .map { candidate ->
            when {
                candidate == normalized -> 0
                candidate.startsWith(normalized) -> 1
                candidate.hasWordStartingWith(normalized) -> 2
                normalized in candidate -> 3
                else -> null
            }
        }.filterNotNull()
        .minOrNull()
}

/** The normalized query used by [localMatchRank] and [searchLocalMusic]. */
fun normalizeLocalQuery(query: String): String = query.foldForSearch().trim()

private fun bestTopResult(
    artist: Pair<LocalArtist, Int>?,
    album: Pair<LocalAlbum, Int>?,
): LocalSearchTopResult? =
    when {
        artist == null && album == null -> null
        album == null -> LocalSearchTopResult.Artist(artist!!.first)
        artist == null -> LocalSearchTopResult.Album(album.first)
        artist.second <= album.second -> LocalSearchTopResult.Artist(artist.first)
        else -> LocalSearchTopResult.Album(album.first)
    }

private fun String.hasWordStartingWith(query: String): Boolean =
    LOCAL_SEARCH_WORD_SPLIT
        .split(this)
        .asSequence()
        .filter(String::isNotEmpty)
        .any { it.startsWith(query) }

private val LOCAL_SEARCH_WORD_SPLIT = Regex("""[\s\-_/.,:;!?()\[\]{}]+""")
