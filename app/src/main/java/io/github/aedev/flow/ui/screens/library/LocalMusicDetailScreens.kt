package io.github.aedev.flow.ui.screens.library

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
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
import io.github.aedev.flow.data.localmedia.toMusicTrack
import io.github.aedev.flow.ui.components.layout.flowBottomContentPadding
import io.github.aedev.flow.ui.components.layout.topbar.FlowTopBar
import io.github.aedev.flow.ui.components.shared.FlowNavRow

/** One artist of the device library, at its own route so the back arrow leaves it. */
@Composable
internal fun LocalArtistScreen(
    artistKey: String,
    onBack: () -> Unit,
    onPlay: (LocalPlayRequest) -> Unit,
    viewModel: LocalMusicDetailViewModel = hiltViewModel(),
) {
    val artist by remember(artistKey) { viewModel.artist(artistKey) }.collectAsStateWithLifecycle(null)
    LocalMusicDetailPage(
        title = artist?.name ?: stringResource(R.string.local_artist_title),
        subtitle = artist?.let { pluralStringResource(R.plurals.local_detail_songs, it.songCount, it.songCount) },
        songs = artist?.songs.orEmpty(),
        playLabel = stringResource(R.string.local_play_artist),
        onBack = onBack,
        onPlay = onPlay,
    )
}

/** One album of the device library, in track order. */
@Composable
internal fun LocalAlbumScreen(
    albumKey: String,
    onBack: () -> Unit,
    onPlay: (LocalPlayRequest) -> Unit,
    viewModel: LocalMusicDetailViewModel = hiltViewModel(),
) {
    val album by remember(albumKey) { viewModel.album(albumKey) }.collectAsStateWithLifecycle(null)
    LocalMusicDetailPage(
        title = album?.title ?: stringResource(R.string.local_album_title),
        subtitle = album?.let { entry -> listOfNotNull(entry.artist, entry.year?.toString()).joinToString(" · ") },
        songs = album?.songs.orEmpty(),
        playLabel = stringResource(R.string.local_play_album),
        onBack = onBack,
        onPlay = onPlay,
    )
}

/** The rows both detail pages share: a play all row, then each song in the order the library gave. */
@Composable
private fun LocalMusicDetailPage(
    title: String,
    subtitle: String?,
    songs: List<LocalSong>,
    playLabel: String,
    onBack: () -> Unit,
    onPlay: (LocalPlayRequest) -> Unit,
) {
    Scaffold(topBar = { FlowTopBar(title = title, subtitle = subtitle, onBack = onBack) }) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
            contentPadding = PaddingValues(bottom = flowBottomContentPadding(16.dp)),
        ) {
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
        }
    }
}

/** Which songs to start and where in them, from a detail page. */
internal data class LocalPlayRequest(
    val songs: List<LocalSong>,
    val index: Int,
)

/** The device tracks of a play request, for the shared music player. */
internal fun LocalPlayRequest.tracks(): List<io.github.aedev.flow.data.music.model.MusicTrack> = songs.map { it.item.toMusicTrack() }
