package io.github.aedev.flow.ui.screens.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.R
import io.github.aedev.flow.data.localmedia.LocalAlbum
import io.github.aedev.flow.data.localmedia.LocalArtist
import io.github.aedev.flow.data.localmedia.LocalListKeys
import io.github.aedev.flow.data.localmedia.LocalListSection
import io.github.aedev.flow.data.localmedia.LocalMusicSearchResults
import io.github.aedev.flow.data.localmedia.LocalRowType
import io.github.aedev.flow.data.localmedia.LocalSearchGroup
import io.github.aedev.flow.data.localmedia.LocalSearchPhase
import io.github.aedev.flow.data.localmedia.LocalSearchTopResult
import io.github.aedev.flow.data.localmedia.LocalSong
import io.github.aedev.flow.ui.components.shared.ArtworkThumbnail
import io.github.aedev.flow.ui.components.shared.FlowSectionHeader
import io.github.aedev.flow.ui.components.shared.MediaRow
import io.github.aedev.flow.utils.formatDurationMillis
import kotlin.random.Random

/** One action set for every local-library list, so song rows behave like the rest of the browser. */
internal class LocalLibraryActions(
    val onPlaySongs: (List<LocalSong>, Int, Boolean) -> Unit,
    val onLongClick: (LocalSong) -> Unit,
    val onOpenArtist: (String) -> Unit,
    val onOpenAlbum: (String) -> Unit,
    val onOpenGenre: (String) -> Unit,
    /** A Flow download a search matched: played with the matched downloads, long-pressed, liked (ULTRA-020). */
    val onPlayDownloads: (List<LocalMusicEntry>, Int, Boolean) -> Unit,
    val onLongClickDownload: (LocalMusicEntry) -> Unit,
    val onToggleLike: (String) -> Unit,
)

/** The full list a grouped-search Play all queues: every match, not the capped rows on screen. */
internal fun searchPlayAllList(results: LocalMusicSearchResults): List<LocalSong> = results.songs

/** The list a hierarchy detail Play all queues: that artist's, album's or genre's songs, verbatim. */
internal fun detailPlayAllList(songs: List<LocalSong>): List<LocalSong> = songs

/** Where a Shuffle queue starts within a list of [size]; 0 when the list is empty. */
internal fun shuffleStartIndex(
    size: Int,
    random: Random = Random.Default,
): Int = if (size > 0) random.nextInt(size) else 0

/**
 * The music segment's hierarchy: Songs stay in [LocalMediaContent], while Artists, Albums and
 * Genres, their detail lists, and the grouped search results are emitted here into the same grid.
 */
internal fun LazyGridScope.localMusicLibraryItems(
    state: LocalMediaUiState,
    search: LocalSourceSearch,
    expandedSearch: Set<LocalSearchGroup>,
    onToggleSearchGroup: (LocalSearchGroup) -> Unit,
    actions: LocalLibraryActions,
) {
    val query = state.selection.filters.query
    val detailArtist = state.openArtist
    val detailAlbum = state.openAlbum
    val detailGenre = state.openGenre
    when {
        detailArtist != null -> {
            fullSpan("artist_header") { ArtistHeader(detailArtist) }
            fullSpan("artist_play_all") { LocalSongsPlayAllRow(detailPlayAllList(detailArtist.songs), actions) }
            localSongItems(LocalListSection.BROWSE, detailArtist.songs, actions)
        }

        detailAlbum != null -> {
            fullSpan("album_header") { AlbumHeader(detailAlbum) }
            fullSpan("album_play_all") { LocalSongsPlayAllRow(detailPlayAllList(detailAlbum.songs), actions) }
            albumSongItems(detailAlbum, actions)
        }

        detailGenre != null -> {
            fullSpan("genre_header") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text(detailGenre.name, style = MaterialTheme.typography.headlineSmall)
                    Text(
                        pluralStringResource(R.plurals.songs_count_template, detailGenre.songCount, detailGenre.songCount),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            fullSpan("genre_play_all") { LocalSongsPlayAllRow(detailPlayAllList(detailGenre.songs), actions) }
            localSongItems(LocalListSection.BROWSE, detailGenre.songs, actions)
        }

        query.isNotBlank() -> {
            groupedSearchItems(state, search, expandedSearch, onToggleSearchGroup, actions)
        }

        state.selection.view == LocalView.ARTISTS -> {
            fullSpan("artists_header") { FlowSectionHeader(stringResource(R.string.local_view_artists)) }
            itemsIndexed(
                state.musicLibrary.artists,
                key = { _, artist -> LocalListKeys.artist(LocalListSection.BROWSE, artist) },
                contentType = { _, _ -> LocalRowType.ARTIST.contentType },
            ) { index, artist ->
                ArtistRow(
                    artist = artist,
                    onClick = { actions.onOpenArtist(artist.key) },
                    modifier = Modifier.padding(bottom = if (index == state.musicLibrary.artists.lastIndex) 0.dp else 4.dp),
                )
            }
        }

        state.selection.view == LocalView.ALBUMS -> {
            fullSpan("albums_header") { FlowSectionHeader(stringResource(R.string.local_view_albums)) }
            itemsIndexed(
                state.musicLibrary.albums,
                key = { _, album -> LocalListKeys.album(LocalListSection.BROWSE, album) },
                contentType = { _, _ -> LocalRowType.ALBUM.contentType },
            ) { index, album ->
                AlbumRow(
                    album = album,
                    onClick = { actions.onOpenAlbum(album.key) },
                    modifier = Modifier.padding(bottom = if (index == state.musicLibrary.albums.lastIndex) 0.dp else 4.dp),
                )
            }
        }

        state.selection.view == LocalView.GENRES -> {
            fullSpan("genres_header") { FlowSectionHeader(stringResource(R.string.local_view_genres)) }
            itemsIndexed(
                state.musicLibrary.genres,
                key = { _, genre -> LocalListKeys.genre(LocalListSection.BROWSE, genre) },
                contentType = { _, _ -> LocalRowType.GENRE.contentType },
            ) { index, genre ->
                MediaRow(
                    title = genre.name,
                    subtitle = pluralStringResource(R.plurals.songs_count_template, genre.songCount, genre.songCount),
                    supporting = null,
                    titleMaxLines = 1,
                    onClick = { actions.onOpenGenre(genre.key) },
                    modifier =
                        Modifier
                            .padding(horizontal = 16.dp)
                            .padding(bottom = if (index == state.musicLibrary.genres.lastIndex) 0.dp else 4.dp),
                    thumbnail = { ArtworkThumbnail(thumbnailUrl = null, placeholder = Icons.Outlined.MusicNote) },
                )
            }
        }
    }
}

/**
 * The grouped results from [search], which the view model ranked off the main thread for the
 * chosen source; nothing is matched here. The device's sections show up to their cap, then See
 * all; the Flow downloads matched follow as their own section (ULTRA-020).
 */
private fun LazyGridScope.groupedSearchItems(
    state: LocalMediaUiState,
    search: LocalSourceSearch,
    expanded: Set<LocalSearchGroup>,
    onToggleGroup: (LocalSearchGroup) -> Unit,
    actions: LocalLibraryActions,
) {
    val found = search.results
    // A failed re-read keeps the last good songs listed (ULTRA-028), and those are what search matched: only an empty one is an error.
    val libraryFailed = state.failed && state.musicLibrary.songs.isEmpty()
    val phase = search.phase(state.selection.filters.query, state.selection.musicSource, libraryFailed)
    if (phase != LocalSearchPhase.POPULATED || found == null) {
        fullSpan("search_message") {
            LocalSearchMessage(phase, Modifier.padding(horizontal = 16.dp, vertical = 32.dp))
        }
        return
    }
    val results = found.device
    val playAllSongs = searchPlayAllList(results)
    if (playAllSongs.isNotEmpty()) {
        fullSpan("search_play_all") { LocalSongsPlayAllRow(playAllSongs, actions) }
    }
    results.topResult?.let { top ->
        fullSpan("search_top_header") { FlowSectionHeader(stringResource(R.string.local_library_top_result)) }
        when (top) {
            is LocalSearchTopResult.Artist -> {
                fullSpan(LocalListKeys.topResult(top), LocalRowType.ARTIST.contentType) {
                    ArtistRow(top.artist, onClick = { actions.onOpenArtist(top.artist.key) })
                }
            }

            is LocalSearchTopResult.Album -> {
                fullSpan(LocalListKeys.topResult(top), LocalRowType.ALBUM.contentType) {
                    AlbumRow(top.album, onClick = { actions.onOpenAlbum(top.album.key) })
                }
            }
        }
    }
    val artists = results.shownArtists(LocalSearchGroup.ARTISTS in expanded)
    if (artists.isNotEmpty()) {
        fullSpan("search_artists_header") { FlowSectionHeader(stringResource(R.string.local_view_artists)) }
        itemsIndexed(
            artists,
            key = { _, artist -> LocalListKeys.artist(LocalListSection.SEARCH, artist) },
            contentType = { _, _ -> LocalRowType.ARTIST.contentType },
        ) { _, artist ->
            ArtistRow(artist, onClick = { actions.onOpenArtist(artist.key) })
        }
        searchMoreItem(results, LocalSearchGroup.ARTISTS, expanded, onToggleGroup)
    }
    val albums = results.shownAlbums(LocalSearchGroup.ALBUMS in expanded)
    if (albums.isNotEmpty()) {
        fullSpan("search_albums_header") { FlowSectionHeader(stringResource(R.string.local_view_albums)) }
        itemsIndexed(
            albums,
            key = { _, album -> LocalListKeys.album(LocalListSection.SEARCH, album) },
            contentType = { _, _ -> LocalRowType.ALBUM.contentType },
        ) { _, album ->
            AlbumRow(album, onClick = { actions.onOpenAlbum(album.key) })
        }
        searchMoreItem(results, LocalSearchGroup.ALBUMS, expanded, onToggleGroup)
    }
    val songs = results.shownSongs(LocalSearchGroup.SONGS in expanded)
    if (songs.isNotEmpty()) {
        fullSpan("search_songs_header") { FlowSectionHeader(stringResource(R.string.local_library_songs)) }
        localSongItems(LocalListSection.SEARCH, songs, actions, queue = results.songs)
        searchMoreItem(results, LocalSearchGroup.SONGS, expanded, onToggleGroup)
    }
    downloadSearchItems(found.downloads, actions)
}

private fun LazyGridScope.searchMoreItem(
    results: LocalMusicSearchResults,
    group: LocalSearchGroup,
    expanded: Set<LocalSearchGroup>,
    onToggleGroup: (LocalSearchGroup) -> Unit,
) {
    if (!results.hasMore(group)) return
    fullSpan("search_more_${group.name}") {
        LocalSearchMoreRow(results.total(group), expanded = group in expanded, onToggle = { onToggleGroup(group) })
    }
}

private fun LazyGridScope.localSongItems(
    section: LocalListSection,
    songs: List<LocalSong>,
    actions: LocalLibraryActions,
    // Fork: search shows the first rows of [queue]; a tap queues every match, as Play all does.
    queue: List<LocalSong> = songs,
) {
    itemsIndexed(
        songs,
        key = { _, song -> LocalListKeys.song(section, song) },
        contentType = { _, _ -> LocalRowType.SONG.contentType },
    ) { index, song ->
        MediaRow(
            title = song.title,
            subtitle = song.displaySubtitle,
            supporting = song.durationMs.takeIf { it > 0L }?.let(::formatDurationMillis),
            supportingColor = MaterialTheme.colorScheme.onSurfaceVariant,
            titleMaxLines = 1,
            onClick = { actions.onPlaySongs(queue, index, false) },
            onLongClick = { actions.onLongClick(song) },
            modifier = Modifier.padding(horizontal = 16.dp),
            thumbnail = { ArtworkThumbnail(artwork = song.artwork, placeholder = Icons.Outlined.MusicNote) },
        )
    }
}

private fun LazyGridScope.albumSongItems(
    album: LocalAlbum,
    actions: LocalLibraryActions,
) {
    val songs = album.songs
    itemsIndexed(
        songs,
        key = { _, song -> LocalListKeys.song(LocalListSection.BROWSE, song) },
        contentType = { _, _ -> LocalRowType.SONG.contentType },
    ) { index, song ->
        MediaRow(
            title = if (song.trackNumber > 0) "${song.trackNumber}. ${song.title}" else song.title,
            subtitle = song.displayArtist.takeIf { song.displayArtistKey != album.artistKey },
            supporting = song.durationMs.takeIf { it > 0L }?.let(::formatDurationMillis),
            supportingColor = MaterialTheme.colorScheme.onSurfaceVariant,
            titleMaxLines = 1,
            onClick = { actions.onPlaySongs(songs, index, false) },
            onLongClick = { actions.onLongClick(song) },
            modifier = Modifier.padding(horizontal = 16.dp),
            thumbnail = { ArtworkThumbnail(artwork = song.artwork, placeholder = Icons.Outlined.MusicNote) },
        )
    }
    fullSpan("album_total") {
        Text(
            text = formatDurationMillis(album.durationMs),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
        )
    }
}

/** Count plus Shuffle and Play all for [songs], as the ALL view's summary row plays its full list. */
@Composable
private fun LocalSongsPlayAllRow(
    songs: List<LocalSong>,
    actions: LocalLibraryActions,
) {
    if (songs.isEmpty()) return
    PlayAllCountRow(
        count = songs.size,
        onShuffle = { actions.onPlaySongs(songs, shuffleStartIndex(songs.size), true) },
        onPlayAll = { actions.onPlaySongs(songs, 0, false) },
    )
}

/** A song count with Shuffle and Play all, for any list of songs. */
@Composable
internal fun PlayAllCountRow(
    count: Int,
    onShuffle: () -> Unit,
    onPlayAll: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = pluralStringResource(R.plurals.local_songs_count, count, count),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        FilledTonalIconButton(onClick = onShuffle) {
            Icon(Icons.Filled.Shuffle, contentDescription = stringResource(R.string.shuffle))
        }
        FilledTonalIconButton(onClick = onPlayAll) {
            Icon(Icons.Filled.PlayArrow, contentDescription = stringResource(R.string.play_all))
        }
    }
}

@Composable
private fun ArtistHeader(artist: LocalArtist) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        ArtworkThumbnail(
            artwork = artist.artwork,
            shape = CircleShape,
            modifier = Modifier.size(72.dp),
            placeholder = Icons.Outlined.MusicNote,
        )
        Column(Modifier.padding(start = 16.dp)) {
            Text(artist.name, style = MaterialTheme.typography.headlineSmall)
            Text(
                text =
                    listOf(
                        pluralStringResource(R.plurals.albums_count_template, artist.albumCount, artist.albumCount),
                        pluralStringResource(R.plurals.songs_count_template, artist.songCount, artist.songCount),
                    ).joinToString(stringResource(R.string.list_separator_dot)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AlbumHeader(album: LocalAlbum) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        ArtworkThumbnail(
            artwork = album.artwork,
            modifier = Modifier.size(72.dp),
            placeholder = Icons.Outlined.MusicNote,
        )
        Column(Modifier.padding(start = 16.dp)) {
            Text(album.title, style = MaterialTheme.typography.headlineSmall)
            Text(
                album.artist,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text =
                    listOfNotNull(
                        album.year?.toString(),
                        pluralStringResource(R.plurals.songs_count_template, album.songCount, album.songCount),
                    ).joinToString(stringResource(R.string.list_separator_dot)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ArtistRow(
    artist: LocalArtist,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    MediaRow(
        title = artist.name,
        subtitle =
            listOf(
                pluralStringResource(R.plurals.albums_count_template, artist.albumCount, artist.albumCount),
                pluralStringResource(R.plurals.songs_count_template, artist.songCount, artist.songCount),
            ).joinToString(stringResource(R.string.list_separator_dot)),
        supporting = null,
        titleMaxLines = 1,
        onClick = onClick,
        modifier = modifier.padding(horizontal = 16.dp),
        thumbnail = {
            ArtworkThumbnail(
                artwork = artist.artwork,
                shape = CircleShape,
                placeholder = Icons.Outlined.MusicNote,
            )
        },
    )
}

@Composable
private fun AlbumRow(
    album: LocalAlbum,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    MediaRow(
        title = album.title,
        subtitle = album.artist,
        supporting =
            listOfNotNull(
                album.year?.toString(),
                pluralStringResource(R.plurals.songs_count_template, album.songCount, album.songCount),
            ).joinToString(stringResource(R.string.list_separator_dot)),
        supportingColor = MaterialTheme.colorScheme.onSurfaceVariant,
        titleMaxLines = 1,
        onClick = onClick,
        modifier = modifier.padding(horizontal = 16.dp),
        thumbnail = { ArtworkThumbnail(artwork = album.artwork, placeholder = Icons.Outlined.MusicNote) },
    )
}

private fun LazyGridScope.fullSpan(
    key: String,
    contentType: String = key,
    content: @Composable () -> Unit,
) {
    item(key = key, span = { GridItemSpan(maxLineSpan) }, contentType = contentType) { content() }
}
