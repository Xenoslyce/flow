package io.github.aedev.flow.ui.screens.music

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.R
import io.github.aedev.flow.data.localmedia.LocalAlbum
import io.github.aedev.flow.data.localmedia.LocalArtist
import io.github.aedev.flow.data.localmedia.LocalFolder
import io.github.aedev.flow.data.localmedia.LocalGenre
import io.github.aedev.flow.data.localmedia.LocalListKeys
import io.github.aedev.flow.data.localmedia.LocalListSection
import io.github.aedev.flow.data.localmedia.LocalMusicLibrary
import io.github.aedev.flow.data.localmedia.LocalMusicSearchResults
import io.github.aedev.flow.data.localmedia.LocalRowType
import io.github.aedev.flow.data.localmedia.LocalSearchGroup
import io.github.aedev.flow.data.localmedia.LocalSearchPhase
import io.github.aedev.flow.data.localmedia.LocalSearchState
import io.github.aedev.flow.data.localmedia.LocalSearchTopResult
import io.github.aedev.flow.data.localmedia.LocalSong
import io.github.aedev.flow.data.localmedia.toMusicTrack
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.ui.components.layout.flowBottomContentPadding
import io.github.aedev.flow.ui.components.shared.ArtworkThumbnail
import io.github.aedev.flow.ui.components.shared.FlowNavRow
import io.github.aedev.flow.ui.components.shared.FlowSearchField
import io.github.aedev.flow.ui.components.shared.FlowSectionHeader
import io.github.aedev.flow.ui.components.shared.MediaRow
import io.github.aedev.flow.ui.screens.library.LocalSearchGroupsSaver
import io.github.aedev.flow.ui.screens.library.LocalSearchMessage
import io.github.aedev.flow.ui.screens.library.LocalSearchMoreRow
import io.github.aedev.flow.utils.formatDurationMillis

private val RowPadding = 16.dp
private val ListThumbnailSize = 48.dp
private val PaneBottomClearance = 96.dp
private const val DOT_SEPARATOR = " · "
private const val HEADER_TYPE = "local_header"
private const val MESSAGE_TYPE = "local_message"

/** The five things the device library is made of. */
private enum class LocalPlace { ROOT, SONGS, ARTISTS, ALBUMS, GENRES, FOLDERS, GENRE_SONGS, FOLDER_SONGS }

/**
 * The Music tab's On this device hierarchy: one search field, then Songs, Artists, Albums, Genres
 * and Folders with counts from the same derived library the local browser uses. A query groups
 * artists, albums and songs, and opens the same artist and album pages the browser opens.
 */
@Composable
internal fun LocalMusicBrowser(
    source: MusicSource,
    onSelectSource: (MusicSource) -> Unit,
    music: OnDeviceMusic?,
    query: String,
    onQueryChange: (String) -> Unit,
    search: LocalSearchState,
    onTrackPlay: (MusicTrack, List<MusicTrack>, String?) -> Unit,
    onLongPressTrack: (MusicTrack) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    topPadding: Dp,
) {
    val library = music?.library ?: LocalMusicLibrary.Empty
    var placeName by rememberSaveable { mutableStateOf(LocalPlace.ROOT.name) }
    var detailKey by rememberSaveable { mutableStateOf("") }
    var expandedSearch by rememberSaveable(query.trim(), stateSaver = LocalSearchGroupsSaver) {
        mutableStateOf(emptySet<LocalSearchGroup>())
    }
    val place = runCatching { LocalPlace.valueOf(placeName) }.getOrDefault(LocalPlace.ROOT)
    val sourceName = stringResource(R.string.music_source_on_device)
    val searchPlaceholder = stringResource(R.string.local_search_placeholder)
    val open = { next: LocalPlace, key: String ->
        placeName = next.name
        detailKey = key
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = topPadding, bottom = flowBottomContentPadding(PaneBottomClearance)),
    ) {
        item(key = "music_source", contentType = "music_source") {
            MusicSourceChips(
                source = source,
                onSelect = onSelectSource,
                modifier = Modifier.padding(start = RowPadding, end = RowPadding, bottom = 8.dp),
            )
        }
        item(key = "local_search", contentType = "local_search_field") {
            FlowSearchField(
                query = query,
                onQueryChange = onQueryChange,
                placeholder = searchPlaceholder,
                onClear = { onQueryChange("") },
                modifier = Modifier.padding(horizontal = RowPadding, vertical = 8.dp),
            )
        }
        if (music == null) {
            item(key = "local_loading", contentType = MESSAGE_TYPE) {
                Text(
                    text = stringResource(R.string.local_library_scanning),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = RowPadding, vertical = 24.dp),
                )
            }
            return@LazyColumn
        }
        if (library.songs.isEmpty()) {
            item(key = "local_empty", contentType = MESSAGE_TYPE) {
                Text(
                    text = stringResource(if (music.failed) R.string.local_load_failed else R.string.local_library_no_music),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = RowPadding, vertical = 24.dp),
                )
            }
            return@LazyColumn
        }
        if (query.isNotBlank()) {
            val searchActions = SearchActions(onOpenAlbum, onOpenArtist, onLongPressTrack, onTrackPlay, sourceName)
            searchItems(search.phase(query, libraryFailed = music.failed), search.results, expandedSearch, searchActions) { group ->
                expandedSearch = if (group in expandedSearch) expandedSearch - group else expandedSearch + group
            }
            return@LazyColumn
        }
        when (place) {
            LocalPlace.ROOT -> {
                sectionRow("songs", {
                    stringResource(R.string.local_view_songs)
                }, library.songs.size, R.plurals.songs_count_template, Icons.Outlined.MusicNote) {
                    open(LocalPlace.SONGS, "")
                }
                sectionRow("artists", {
                    stringResource(R.string.local_view_artists)
                }, library.artists.size, R.plurals.local_artists_count, Icons.Outlined.Person) {
                    open(LocalPlace.ARTISTS, "")
                }
                sectionRow("albums", {
                    stringResource(R.string.local_view_albums)
                }, library.albums.size, R.plurals.albums_count_template, Icons.Outlined.Album) {
                    open(LocalPlace.ALBUMS, "")
                }
                sectionRow("genres", {
                    stringResource(R.string.local_view_genres)
                }, library.genres.size, R.plurals.local_genres_count, Icons.Outlined.Category) {
                    open(LocalPlace.GENRES, "")
                }
                sectionRow("folders", {
                    stringResource(R.string.local_view_folders)
                }, library.folders.size, R.plurals.local_folders_count, Icons.Outlined.Folder) {
                    open(LocalPlace.FOLDERS, "")
                }
            }

            LocalPlace.SONGS -> {
                backItem { open(LocalPlace.ROOT, "") }
                header("songs", { stringResource(R.string.local_view_songs) }, library.songs.size, R.plurals.songs_count_template)
                songItems(LocalListSection.BROWSE, library.songs, onTrackPlay, onLongPressTrack, sourceName)
            }

            LocalPlace.ARTISTS -> {
                backItem { open(LocalPlace.ROOT, "") }
                header("artists", { stringResource(R.string.local_view_artists) }, library.artists.size, R.plurals.local_artists_count)
                artistItems(LocalListSection.BROWSE, library.artists, onOpenArtist)
            }

            LocalPlace.ALBUMS -> {
                backItem { open(LocalPlace.ROOT, "") }
                header("albums", { stringResource(R.string.local_view_albums) }, library.albums.size, R.plurals.albums_count_template)
                albumItems(LocalListSection.BROWSE, library.albums, onOpenAlbum)
            }

            LocalPlace.GENRES -> {
                backItem { open(LocalPlace.ROOT, "") }
                header("genres", { stringResource(R.string.local_view_genres) }, library.genres.size, R.plurals.local_genres_count)
                items(
                    library.genres,
                    key = { LocalListKeys.genre(LocalListSection.BROWSE, it) },
                    contentType = { LocalRowType.GENRE.contentType },
                ) { genre ->
                    LocalGenreRow(genre) { open(LocalPlace.GENRE_SONGS, genre.key) }
                }
            }

            LocalPlace.FOLDERS -> {
                backItem { open(LocalPlace.ROOT, "") }
                header("folders", { stringResource(R.string.local_view_folders) }, library.folders.size, R.plurals.local_folders_count)
                items(
                    library.folders,
                    key = { LocalListKeys.folder(LocalListSection.BROWSE, it) },
                    contentType = { LocalRowType.FOLDER.contentType },
                ) { folder ->
                    LocalFolderRow(folder) { open(LocalPlace.FOLDER_SONGS, folder.key) }
                }
            }

            LocalPlace.GENRE_SONGS -> {
                val genre = library.genres.firstOrNull { it.key == detailKey }
                backItem { open(LocalPlace.GENRES, "") }
                if (genre != null) {
                    header("genre", { genre.name }, genre.songCount, R.plurals.songs_count_template)
                    songItems(LocalListSection.BROWSE, genre.songs, onTrackPlay, onLongPressTrack, sourceName)
                }
            }

            LocalPlace.FOLDER_SONGS -> {
                val folder = library.folders.firstOrNull { it.key == detailKey }
                backItem { open(LocalPlace.FOLDERS, "") }
                if (folder != null) {
                    header("folder", { folder.name }, folder.songCount, R.plurals.songs_count_template)
                    songItems(LocalListSection.BROWSE, folder.songs, onTrackPlay, onLongPressTrack, sourceName)
                }
            }
        }
    }
}

private fun LazyListScope.backItem(onBack: () -> Unit) {
    item(key = "local_back", contentType = "local_back") {
        FlowNavRow(
            title = stringResource(R.string.back),
            leadingIcon = Icons.AutoMirrored.Outlined.ArrowBack,
            showChevron = false,
            onClick = onBack,
        )
    }
}

private fun LazyListScope.header(
    key: String,
    title: @Composable () -> String,
    count: Int,
    countRes: Int,
) {
    item(key = "local_header_$key", contentType = HEADER_TYPE) {
        FlowSectionHeader(text = title())
        Text(
            text = pluralStringResource(countRes, count, count),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = RowPadding),
        )
    }
}

private fun LazyListScope.sectionRow(
    key: String,
    title: @Composable () -> String,
    count: Int,
    countRes: Int,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    item(key = "local_section_$key", contentType = "local_section") {
        MediaRow(
            title = title(),
            subtitle = pluralStringResource(countRes, count, count),
            supporting = null,
            titleMaxLines = 1,
            onClick = onClick,
            modifier = Modifier.padding(horizontal = RowPadding),
            thumbnail = { ArtworkThumbnail(thumbnailUrl = null, placeholder = icon) },
        )
    }
}

@Composable
private fun LocalArtistRow(
    artist: LocalArtist,
    onOpenArtist: (String) -> Unit,
) {
    MediaRow(
        title = artist.name,
        subtitle =
            listOf(
                pluralStringResource(R.plurals.albums_count_template, artist.albumCount, artist.albumCount),
                pluralStringResource(R.plurals.songs_count_template, artist.songCount, artist.songCount),
            ).joinToString(DOT_SEPARATOR),
        supporting = null,
        titleMaxLines = 1,
        onClick = { onOpenArtist(artist.key) },
        modifier = Modifier.padding(horizontal = RowPadding),
        thumbnail = {
            ArtworkThumbnail(
                thumbnailUrl = artist.artworkUri,
                shape = CircleShape,
                modifier = Modifier.size(ListThumbnailSize),
                placeholder = Icons.Outlined.Person,
            )
        },
    )
}

@Composable
private fun LocalAlbumRow(
    album: LocalAlbum,
    onOpenAlbum: (String) -> Unit,
) {
    MediaRow(
        title = album.title,
        subtitle = album.artist,
        supporting = album.year?.toString(),
        supportingColor = MaterialTheme.colorScheme.onSurfaceVariant,
        titleMaxLines = 1,
        onClick = { onOpenAlbum(album.key) },
        modifier = Modifier.padding(horizontal = RowPadding),
        thumbnail = { ArtworkThumbnail(thumbnailUrl = album.artworkUri, placeholder = Icons.Outlined.Album) },
    )
}

@Composable
private fun LocalGenreRow(
    genre: LocalGenre,
    onClick: () -> Unit,
) {
    MediaRow(
        title = genre.name,
        subtitle = pluralStringResource(R.plurals.songs_count_template, genre.songCount, genre.songCount),
        supporting = null,
        titleMaxLines = 1,
        onClick = onClick,
        modifier = Modifier.padding(horizontal = RowPadding),
        thumbnail = { ArtworkThumbnail(thumbnailUrl = null, placeholder = Icons.Outlined.Category) },
    )
}

@Composable
private fun LocalFolderRow(
    folder: LocalFolder,
    onClick: () -> Unit,
) {
    MediaRow(
        title = folder.name,
        subtitle = pluralStringResource(R.plurals.songs_count_template, folder.songCount, folder.songCount),
        supporting = null,
        titleMaxLines = 1,
        onClick = onClick,
        modifier = Modifier.padding(horizontal = RowPadding),
        thumbnail = { ArtworkThumbnail(thumbnailUrl = null, placeholder = Icons.Outlined.Folder) },
    )
}

/** A song row; the queue is built from [songs] when the row is played, not when it is drawn. */
@Composable
private fun LocalSongRow(
    song: LocalSong,
    index: Int,
    songs: List<LocalSong>,
    onTrackPlay: (MusicTrack, List<MusicTrack>, String?) -> Unit,
    onLongPressTrack: (MusicTrack) -> Unit,
    sourceName: String,
) {
    MediaRow(
        title = song.title,
        subtitle = song.displaySubtitle,
        supporting = song.durationMs.takeIf { it > 0L }?.let(::formatDurationMillis),
        supportingColor = MaterialTheme.colorScheme.onSurfaceVariant,
        titleMaxLines = 1,
        onClick = {
            val queue = songs.map { it.item.toMusicTrack() }
            onTrackPlay(queue[index], queue, sourceName)
        },
        onLongClick = { onLongPressTrack(song.item.toMusicTrack()) },
        modifier = Modifier.padding(horizontal = RowPadding),
        thumbnail = { ArtworkThumbnail(thumbnailUrl = song.artworkUri, placeholder = Icons.Outlined.MusicNote) },
    )
}

private fun LazyListScope.artistItems(
    section: LocalListSection,
    artists: List<LocalArtist>,
    onOpenArtist: (String) -> Unit,
) {
    items(artists, key = { LocalListKeys.artist(section, it) }, contentType = { LocalRowType.ARTIST.contentType }) { artist ->
        LocalArtistRow(artist, onOpenArtist)
    }
}

private fun LazyListScope.albumItems(
    section: LocalListSection,
    albums: List<LocalAlbum>,
    onOpenAlbum: (String) -> Unit,
) {
    items(albums, key = { LocalListKeys.album(section, it) }, contentType = { LocalRowType.ALBUM.contentType }) { album ->
        LocalAlbumRow(album, onOpenAlbum)
    }
}

private fun LazyListScope.songItems(
    section: LocalListSection,
    songs: List<LocalSong>,
    onTrackPlay: (MusicTrack, List<MusicTrack>, String?) -> Unit,
    onLongPressTrack: (MusicTrack) -> Unit,
    sourceName: String,
) {
    itemsIndexed(
        songs,
        key = { _, song -> LocalListKeys.song(section, song) },
        contentType = { _, _ -> LocalRowType.SONG.contentType },
    ) { index, song ->
        LocalSongRow(song, index, songs, onTrackPlay, onLongPressTrack, sourceName)
    }
}

/** What a search row does when tapped, gathered so the grouped results take one argument. */
private class SearchActions(
    val onOpenAlbum: (String) -> Unit,
    val onOpenArtist: (String) -> Unit,
    val onLongPressTrack: (MusicTrack) -> Unit,
    val onTrackPlay: (MusicTrack, List<MusicTrack>, String?) -> Unit,
    val sourceName: String,
)

/**
 * The grouped results the view model ranked off the main thread; nothing is matched here. Each
 * section shows up to its cap, then See all. Loading, no match and a failed scan show one message.
 */
private fun LazyListScope.searchItems(
    phase: LocalSearchPhase,
    results: LocalMusicSearchResults?,
    expanded: Set<LocalSearchGroup>,
    actions: SearchActions,
    onToggleGroup: (LocalSearchGroup) -> Unit,
) {
    if (phase != LocalSearchPhase.POPULATED || results == null) {
        item(key = "local_search_message", contentType = MESSAGE_TYPE) {
            LocalSearchMessage(phase, Modifier.padding(horizontal = RowPadding, vertical = 24.dp))
        }
        return
    }
    results.topResult?.let { top ->
        item(key = "local_search_top_header", contentType = HEADER_TYPE) {
            FlowSectionHeader(stringResource(R.string.local_library_top_result))
        }
        when (top) {
            is LocalSearchTopResult.Artist -> {
                item(key = LocalListKeys.topResult(top), contentType = LocalRowType.ARTIST.contentType) {
                    LocalArtistRow(top.artist, actions.onOpenArtist)
                }
            }

            is LocalSearchTopResult.Album -> {
                item(key = LocalListKeys.topResult(top), contentType = LocalRowType.ALBUM.contentType) {
                    LocalAlbumRow(top.album, actions.onOpenAlbum)
                }
            }
        }
    }
    val artists = results.shownArtists(LocalSearchGroup.ARTISTS in expanded)
    if (artists.isNotEmpty()) {
        item(key = "local_search_artists_header", contentType = HEADER_TYPE) {
            FlowSectionHeader(stringResource(R.string.local_view_artists))
        }
        artistItems(LocalListSection.SEARCH, artists, actions.onOpenArtist)
        moreItem(results, LocalSearchGroup.ARTISTS, expanded, onToggleGroup)
    }
    val albums = results.shownAlbums(LocalSearchGroup.ALBUMS in expanded)
    if (albums.isNotEmpty()) {
        item(key = "local_search_albums_header", contentType = HEADER_TYPE) {
            FlowSectionHeader(stringResource(R.string.local_view_albums))
        }
        albumItems(LocalListSection.SEARCH, albums, actions.onOpenAlbum)
        moreItem(results, LocalSearchGroup.ALBUMS, expanded, onToggleGroup)
    }
    val songs = results.shownSongs(LocalSearchGroup.SONGS in expanded)
    if (songs.isNotEmpty()) {
        item(key = "local_search_songs_header", contentType = HEADER_TYPE) {
            FlowSectionHeader(stringResource(R.string.local_view_songs))
        }
        songItems(LocalListSection.SEARCH, songs, actions.onTrackPlay, actions.onLongPressTrack, actions.sourceName)
        moreItem(results, LocalSearchGroup.SONGS, expanded, onToggleGroup)
    }
}

private fun LazyListScope.moreItem(
    results: LocalMusicSearchResults,
    group: LocalSearchGroup,
    expanded: Set<LocalSearchGroup>,
    onToggleGroup: (LocalSearchGroup) -> Unit,
) {
    if (!results.hasMore(group)) return
    item(key = "local_search_more_${group.name}", contentType = "local_search_more") {
        LocalSearchMoreRow(total = results.total(group), expanded = group in expanded, onToggle = { onToggleGroup(group) })
    }
}
