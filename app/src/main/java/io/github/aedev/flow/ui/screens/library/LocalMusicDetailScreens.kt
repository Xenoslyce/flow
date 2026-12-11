package io.github.aedev.flow.ui.screens.library

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.R
import io.github.aedev.flow.data.localmedia.LocalListKeys
import io.github.aedev.flow.data.localmedia.LocalListSection
import io.github.aedev.flow.data.localmedia.LocalRowType
import io.github.aedev.flow.data.localmedia.LocalSong
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.ui.components.layout.flowBottomContentPadding
import io.github.aedev.flow.ui.components.layout.topbar.FlowTopBar
import io.github.aedev.flow.ui.components.music.sheet.LocalMusicMenus
import io.github.aedev.flow.ui.components.shared.ArtworkThumbnail
import io.github.aedev.flow.ui.components.shared.FlowNavRow
import io.github.aedev.flow.ui.screens.music.ArtistSourcesViewModel
import io.github.aedev.flow.ui.screens.music.artistWebShelves
import io.github.aedev.flow.ui.screens.music.deviceAlbumShelf

/**
 * One artist of the device library, at its own route so the back arrow leaves it. Their device
 * albums lead, then every song, then what SoundCloud and Bandcamp credit to them; a row opens their
 * YouTube Music page when one has their name.
 */
@Composable
internal fun LocalArtistScreen(
    artistKey: String,
    onBack: () -> Unit,
    onPlay: (LocalPlayRequest) -> Unit,
    onOpenAlbum: ((String) -> Unit)? = null,
    onOpenYouTubeArtist: ((String) -> Unit)? = null,
    onPlayTracks: (MusicTrack, List<MusicTrack>) -> Unit = { _, _ -> },
    viewModel: LocalMusicDetailViewModel = hiltViewModel(),
    otherSources: ArtistSourcesViewModel = hiltViewModel(),
) {
    val artist by remember(artistKey) { viewModel.artist(artistKey) }.collectAsStateWithLifecycle(null)
    val sources by otherSources.sources.collectAsStateWithLifecycle()
    val musicMenus = LocalMusicMenus.current
    val name = artist?.name
    LaunchedEffect(name, artistKey) {
        if (name != null) otherSources.show(name, deviceKey = artistKey, findOnYouTube = onOpenYouTubeArtist != null)
    }
    LocalMusicDetailPage(
        title = name ?: stringResource(R.string.local_artist_title),
        subtitle = artist?.let { pluralStringResource(R.plurals.local_detail_songs, it.songCount, it.songCount) },
        songs = artist?.songs.orEmpty(),
        playLabel = stringResource(R.string.local_play_artist),
        onBack = onBack,
        onPlay = onPlay,
        header = {
            val page = sources.youTube
            if (page != null && onOpenYouTubeArtist != null) {
                item(key = "youtube_artist", contentType = "youtube_artist") {
                    FlowNavRow(
                        title = stringResource(R.string.local_open_on_youtube_music),
                        supportingText = page.name,
                        onClick = { onOpenYouTubeArtist(page.id) },
                        leadingContent = { ArtworkThumbnail(thumbnailUrl = page.thumbnailUrl, shape = CircleShape) },
                    )
                }
            }
            deviceAlbumShelf(sources.device, onOpenAlbum, onOpenArtist = null, onTrackClick = onPlayTracks)
        },
        footer = { artistWebShelves(sources, otherSources::loadWeb, onPlayTracks, musicMenus::openSong) },
    )
}

/**
 * One album of the device library, in track order, with rows to its artist's device page and to
 * its release on YouTube Music when one has its title and artist.
 */
@Composable
internal fun LocalAlbumScreen(
    albumKey: String,
    onBack: () -> Unit,
    onPlay: (LocalPlayRequest) -> Unit,
    onOpenArtist: ((String) -> Unit)? = null,
    onOpenYouTubeAlbum: ((String) -> Unit)? = null,
    viewModel: LocalMusicDetailViewModel = hiltViewModel(),
    links: LocalAlbumLinksViewModel = hiltViewModel(),
) {
    val album by remember(albumKey) { viewModel.album(albumKey) }.collectAsStateWithLifecycle(null)
    val youTube by links.youTube.collectAsStateWithLifecycle()
    val tagged = album?.takeIf { entry -> entry.songs.any { it.item.album.isNotBlank() } }
    LaunchedEffect(tagged?.title, tagged?.artist) {
        if (tagged != null && onOpenYouTubeAlbum != null) links.find(tagged.title, tagged.artist)
    }
    LocalMusicDetailPage(
        title = album?.title ?: stringResource(R.string.local_album_title),
        subtitle = album?.let { entry -> listOfNotNull(entry.artist, entry.year?.toString()).joinToString(" · ") },
        songs = album?.songs.orEmpty(),
        playLabel = stringResource(R.string.local_play_album),
        onBack = onBack,
        onPlay = onPlay,
        header = {
            val release = youTube
            if (release != null && onOpenYouTubeAlbum != null) {
                item(key = "youtube_album", contentType = "youtube_album") {
                    FlowNavRow(
                        title = stringResource(R.string.local_open_on_youtube_music),
                        supportingText = release.artist.takeIf(String::isNotBlank)?.let { "${release.title} · $it" } ?: release.title,
                        onClick = { onOpenYouTubeAlbum(release.id) },
                        leadingContent = { ArtworkThumbnail(thumbnailUrl = release.thumbnailUrl) },
                    )
                }
            }
            val artist = album
            if (artist != null && onOpenArtist != null) {
                item(key = "album_artist", contentType = "album_artist") {
                    FlowNavRow(
                        title = stringResource(R.string.local_album_more_by, artist.artist),
                        onClick = { onOpenArtist(artist.artistKey) },
                    )
                }
            }
        },
    )
}

/**
 * The rows both detail pages share: a play all row, then each song in the order the library gave,
 * with whatever [header] and [footer] the page adds around them.
 */
@Composable
private fun LocalMusicDetailPage(
    title: String,
    subtitle: String?,
    songs: List<LocalSong>,
    playLabel: String,
    onBack: () -> Unit,
    onPlay: (LocalPlayRequest) -> Unit,
    header: LazyListScope.() -> Unit = {},
    footer: LazyListScope.() -> Unit = {},
) {
    Scaffold(topBar = { FlowTopBar(title = title, subtitle = subtitle, onBack = onBack) }) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
            contentPadding = PaddingValues(bottom = flowBottomContentPadding(16.dp)),
        ) {
            header()
            item(key = "play_all", contentType = "play_all") {
                FlowNavRow(
                    title = playLabel,
                    onClick = { if (songs.isNotEmpty()) onPlay(LocalPlayRequest(songs, 0)) },
                    showChevron = false,
                )
            }
            itemsIndexed(
                songs,
                key = { _, song -> LocalListKeys.song(LocalListSection.BROWSE, song) },
                contentType = { _, _ -> LocalRowType.SONG.contentType },
            ) { index, song ->
                FlowNavRow(
                    title = song.title,
                    supportingText = song.displayArtist,
                    onClick = { onPlay(LocalPlayRequest(songs, index)) },
                    showChevron = false,
                )
            }
            footer()
        }
    }
}

/** Which songs to start and where in them, from a detail page. */
internal data class LocalPlayRequest(
    val songs: List<LocalSong>,
    val index: Int,
)

/** The device tracks of a play request, for the shared music player. */
internal fun LocalPlayRequest.tracks(): List<MusicTrack> = songs.map(LocalSong::track)
