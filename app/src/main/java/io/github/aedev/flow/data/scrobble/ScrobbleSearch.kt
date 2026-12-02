package io.github.aedev.flow.data.scrobble

import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.newmusic.InnertubeMusicService
import io.github.aedev.flow.data.recommendation.music.FavouriteArtist
import io.github.aedev.flow.data.recommendation.music.FavouriteArtistCatalog
import io.github.aedev.flow.innertube.YouTube
import io.github.aedev.flow.innertube.models.SongItem
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

// Fork: the same bounded search LastFmDiscovery and TasteImport keep private, shared here so those upstream files stay untouched.
private const val PARALLEL_SEARCHES = 4

/** One bounded round of searches per chunk, never a search per item all at once; a failed search finds nothing. */
internal suspend fun <T, R : Any> searchInRounds(
    items: List<T>,
    search: suspend (T) -> R?,
): List<R?> =
    items.chunked(PARALLEL_SEARCHES).flatMap { chunk ->
        coroutineScope { chunk.map { item -> async { runCatching { search(item) }.getOrNull() } }.awaitAll() }
    }

/** The first YouTube Music song for "[artist] [title]" credited to [artist]; a song by someone else is skipped. */
internal suspend fun findScrobbledSong(
    artist: String,
    title: String,
): MusicTrack? {
    val wanted = artist.matchKey()
    return YouTube
        .search("$artist $title", YouTube.SearchFilter.FILTER_SONG)
        .getOrNull()
        ?.items
        ?.filterIsInstance<SongItem>()
        ?.firstOrNull { song -> song.artists.any { it.name.matchKey() == wanted } }
        ?.let(InnertubeMusicService::convertToMusicTrack)
}

/** The YouTube Music artist named exactly [name]; a near match is skipped rather than guessed. */
internal suspend fun FavouriteArtistCatalog.exactArtist(name: String): FavouriteArtist? {
    val wanted = name.matchKey()
    return search(name).firstOrNull { it.name.matchKey() == wanted }
}
