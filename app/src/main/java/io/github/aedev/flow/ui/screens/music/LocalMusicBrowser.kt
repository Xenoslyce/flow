package io.github.aedev.flow.ui.screens.music

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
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
import io.github.aedev.flow.data.localmedia.LocalGenre
import io.github.aedev.flow.data.localmedia.LocalMusicLibrary
import io.github.aedev.flow.data.localmedia.LocalMusicSearchResults
import io.github.aedev.flow.data.localmedia.LocalSearchTopResult
import io.github.aedev.flow.data.localmedia.LocalSong
import io.github.aedev.flow.data.localmedia.searchLocalMusic
import io.github.aedev.flow.data.localmedia.toMusicTrack
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.ui.components.layout.flowBottomContentPadding
import io.github.aedev.flow.ui.components.search.SUGGESTION_DEBOUNCE_MS
import io.github.aedev.flow.ui.components.shared.ArtworkThumbnail
import io.github.aedev.flow.ui.components.shared.FlowNavRow
import io.github.aedev.flow.ui.components.shared.FlowSearchField
import io.github.aedev.flow.ui.components.shared.FlowSectionHeader
import io.github.aedev.flow.ui.components.shared.MediaRow
import io.github.aedev.flow.utils.formatDurationMillis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val RowPadding = 16.dp
private val ListThumbnailSize = 48.dp
private val PaneBottomClearance = 96.dp
private const val DOT_SEPARATOR = " · "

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
    onTrackPlay: (MusicTrack, List<MusicTrack>, String?) -> Unit,
    onLongPressTrack: (MusicTrack) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    topPadding: Dp,
) {
    val songs = music?.songs.orEmpty()
    val library = remember(songs) { LocalMusicLibrary.fromSongs(songs) }
    var placeName by rememberSaveable { mutableStateOf(LocalPlace.ROOT.name) }
    var detailKey by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var appliedQuery by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(query) {
        delay(SUGGESTION_DEBOUNCE_MS)
        appliedQuery = query
    }
    val results by produceState<LocalMusicSearchResults?>(null, appliedQuery, library) {
        value =
            if (appliedQuery.isBlank()) {
                null
            } else {
                withContext(Dispatchers.Default) { searchLocalMusic(library, appliedQuery) }
            }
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
        item(key = "music_source") {
            MusicSourceChips(
                source = source,
                onSelect = onSelectSource,
                modifier = Modifier.padding(start = RowPadding, end = RowPadding, bottom = 8.dp),
            )
        }
        item(key = "local_search") {
            FlowSearchField(
                query = query,
                onQueryChange = { query = it },
                placeholder = searchPlaceholder,
                onClear = { query = "" },
                modifier = Modifier.padding(horizontal = RowPadding, vertical = 8.dp),
            )
        }
        if (music == null) {
            item(key = "local_loading") {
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
            item(key = "local_empty") {
                Text(
                    text = stringResource(R.string.local_library_no_music),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = RowPadding, vertical = 24.dp),
                )
            }
            return@LazyColumn
        }
        val searched = results
        if (appliedQuery.isNotBlank() && searched != null) {
            searchItems(searched, onOpenAlbum, onOpenArtist, onLongPressTrack, onTrackPlay, sourceName)
            return@LazyColumn
        }
        val list = this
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
                songItems(library.songs, onTrackPlay, onLongPressTrack, sourceName)
            }

            LocalPlace.ARTISTS -> {
                backItem { open(LocalPlace.ROOT, "") }
                header("artists", { stringResource(R.string.local_view_artists) }, library.artists.size, R.plurals.local_artists_count)
                itemsIndexed(library.artists, key = { _, artist -> "local_artist_${artist.key}" }) { _, artist ->
                    list.artistRow(artist, onOpenArtist)
                }
            }

            LocalPlace.ALBUMS -> {
                backItem { open(LocalPlace.ROOT, "") }
                header("albums", { stringResource(R.string.local_view_albums) }, library.albums.size, R.plurals.albums_count_template)
                itemsIndexed(library.albums, key = { _, album -> "local_album_${album.key}" }) { _, album ->
                    list.albumRow(album, onOpenAlbum)
                }
            }

            LocalPlace.GENRES -> {
                backItem { open(LocalPlace.ROOT, "") }
                header("genres", { stringResource(R.string.local_view_genres) }, library.genres.size, R.plurals.local_genres_count)
                itemsIndexed(library.genres, key = { _, genre -> "local_genre_${genre.key}" }) { _, genre ->
                    list.genreRow(genre) { open(LocalPlace.GENRE_SONGS, genre.key) }
                }
            }

            LocalPlace.FOLDERS -> {
                backItem { open(LocalPlace.ROOT, "") }
                header("folders", { stringResource(R.string.local_view_folders) }, library.folders.size, R.plurals.local_folders_count)
                itemsIndexed(library.folders, key = { _, folder -> "local_folder_${folder.key}" }) { _, folder ->
                    MediaRow(
                        title = folder.name,
                        subtitle = pluralStringResource(R.plurals.songs_count_template, folder.songCount, folder.songCount),
                        supporting = null,
                        titleMaxLines = 1,
                        onClick = { open(LocalPlace.FOLDER_SONGS, folder.key) },
                        modifier = Modifier.padding(horizontal = RowPadding),
                        thumbnail = { ArtworkThumbnail(thumbnailUrl = null, placeholder = Icons.Outlined.Folder) },
                    )
                }
            }

            LocalPlace.GENRE_SONGS -> {
                val genre = library.genres.firstOrNull { it.key == detailKey }
                backItem { open(LocalPlace.GENRES, "") }
                if (genre != null) {
                    header("genre", { genre.name }, genre.songCount, R.plurals.songs_count_template)
                    songItems(genre.songs, onTrackPlay, onLongPressTrack, sourceName)
                }
            }

            LocalPlace.FOLDER_SONGS -> {
                val folder = library.folders.firstOrNull { it.key == detailKey }
                backItem { open(LocalPlace.FOLDERS, "") }
                if (folder != null) {
                    header("folder", { folder.name }, folder.songCount, R.plurals.songs_count_template)
                    songItems(folder.songs, onTrackPlay, onLongPressTrack, sourceName)
                }
            }
        }
    }
}

private fun LazyListScope.backItem(onBack: () -> Unit) {
    item(key = "local_back") {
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
    item(key = "local_header_$key") {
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
    item(key = "local_section_$key") {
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

private fun LazyListScope.artistRow(
    artist: LocalArtist,
    onOpenArtist: (String) -> Unit,
    keyPrefix: String = "local_artist_row_",
) {
    item(key = "$keyPrefix${artist.key}") {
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
}

private fun LazyListScope.albumRow(
    album: LocalAlbum,
    onOpenAlbum: (String) -> Unit,
    keyPrefix: String = "local_album_row_",
) {
    item(key = "$keyPrefix${album.key}") {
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
}

private fun LazyListScope.genreRow(
    genre: LocalGenre,
    onClick: () -> Unit,
) {
    item(key = "local_genre_row_${genre.key}") {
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
}

@Composable
private fun songRow(
    song: LocalSong,
    index: Int,
    songs: List<LocalSong>,
    onTrackPlay: (MusicTrack, List<MusicTrack>, String?) -> Unit,
    onLongPressTrack: (MusicTrack) -> Unit,
    sourceName: String,
) {
    val queue = remember(songs) { songs.map { it.item.toMusicTrack() } }
    val track = queue.getOrNull(index) ?: return
    MediaRow(
        title = song.title,
        subtitle = song.displaySubtitle,
        supporting = song.durationMs.takeIf { it > 0L }?.let(::formatDurationMillis),
        supportingColor = MaterialTheme.colorScheme.onSurfaceVariant,
        titleMaxLines = 1,
        onClick = { onTrackPlay(track, queue, sourceName) },
        onLongClick = { onLongPressTrack(track) },
        modifier = Modifier.padding(horizontal = RowPadding),
        thumbnail = { ArtworkThumbnail(thumbnailUrl = song.artworkUri, placeholder = Icons.Outlined.MusicNote) },
    )
}

private fun LazyListScope.songItems(
    songs: List<LocalSong>,
    onTrackPlay: (MusicTrack, List<MusicTrack>, String?) -> Unit,
    onLongPressTrack: (MusicTrack) -> Unit,
    sourceName: String,
) {
    itemsIndexed(songs, key = { _, song -> "local_song_${song.item.id}" }) { index, song ->
        songRow(song, index, songs, onTrackPlay, onLongPressTrack, sourceName)
    }
}

private fun LazyListScope.searchItems(
    results: LocalMusicSearchResults,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onLongPressTrack: (MusicTrack) -> Unit,
    onTrackPlay: (MusicTrack, List<MusicTrack>, String?) -> Unit,
    sourceName: String,
) {
    if (results.isEmpty) {
        item(key = "local_search_empty") {
            Text(
                text = stringResource(R.string.local_library_no_match),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = RowPadding, vertical = 24.dp),
            )
        }
        return
    }
    results.topResult?.let { top ->
        item(key = "local_search_top_header") { FlowSectionHeader(stringResource(R.string.local_library_top_result)) }
        when (top) {
            is LocalSearchTopResult.Artist -> artistRow(top.artist, onOpenArtist, keyPrefix = "local_search_top_artist_")
            is LocalSearchTopResult.Album -> albumRow(top.album, onOpenAlbum, keyPrefix = "local_search_top_album_")
        }
    }
    if (results.artists.isNotEmpty()) {
        item(key = "local_search_artists_header") { FlowSectionHeader(stringResource(R.string.local_view_artists)) }
        results.artists.forEach { artist -> artistRow(artist, onOpenArtist) }
    }
    if (results.albums.isNotEmpty()) {
        item(key = "local_search_albums_header") { FlowSectionHeader(stringResource(R.string.local_view_albums)) }
        results.albums.forEach { album -> albumRow(album, onOpenAlbum) }
    }
    if (results.songs.isNotEmpty()) {
        item(key = "local_search_songs_header") { FlowSectionHeader(stringResource(R.string.local_view_songs)) }
        songItems(results.songs, onTrackPlay, onLongPressTrack, sourceName)
    }
}
