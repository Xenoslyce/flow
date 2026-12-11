package io.github.aedev.flow.ui.components.music.sheet

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aedev.flow.R
import io.github.aedev.flow.data.localmedia.DeviceMusic
import io.github.aedev.flow.data.localmedia.LocalMediaIds
import io.github.aedev.flow.data.localmedia.LocalMusicLibrary
import io.github.aedev.flow.data.music.model.MusicArtist
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.pages.SourcePage
import io.github.aedev.flow.data.music.pages.SourcePagesJson
import io.github.aedev.flow.data.music.sources.ExternalMusicIds
import io.github.aedev.flow.data.music.sources.MusicSourceKind
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionRow
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionsViewModel
import io.github.aedev.flow.ui.components.shared.quickactions.actionRow
import io.github.aedev.flow.ui.screens.music.MusicPlayerViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * Fork: where Go to sends the menu of a song from the device, SoundCloud or Bandcamp: its artists'
 * pages and its album's, by the ids [SourcePage] opens on the YouTube Music artist and album routes.
 */
@Immutable
internal data class SongSourcePages(
    val artists: List<MusicArtist>,
    val albumId: String? = null,
    val albumTitle: String = "",
)

/** The pages a SoundCloud or Bandcamp song links to, from its id and page address alone; null for any other song. */
internal fun webSongPages(track: MusicTrack): SongSourcePages? =
    when (ExternalMusicIds.kindOf(track.videoId)) {
        MusicSourceKind.BANDCAMP -> {
            ExternalMusicIds.bandcampIds(track.videoId)?.let { (band, _) ->
                SongSourcePages(
                    artists = listOf(MusicArtist(track.artist, SourcePage.BandcampArtist(band).id)),
                    // A track released on its own has no album to go to; its release opens from the artist.
                    albumId = SourcePage.BandcampSongRelease(track.videoId).id.takeIf { track.album.isNotBlank() },
                    albumTitle = track.album,
                )
            }
        }

        MusicSourceKind.SOUNDCLOUD -> {
            SourcePagesJson.soundCloudAccountUrl(track.sourceUrl)?.let { account ->
                SongSourcePages(artists = listOf(MusicArtist(track.artist, SourcePage.SoundCloudArtist(account).id)))
            }
        }

        null -> {
            null
        }
    }

/** The device file [mediaStoreId]'s artists, each credit its own page, and its album when it is tagged with one. */
internal fun deviceSongPages(
    library: LocalMusicLibrary,
    mediaStoreId: Long,
): SongSourcePages? {
    val song = library.songs.firstOrNull { it.item.id == mediaStoreId } ?: return null
    val artists = song.artistKeys.mapNotNull { key -> library.artist(key)?.let { MusicArtist(it.name, SourcePage.DeviceArtist(key).id) } }
    val album = library.album(song.albumKey)?.takeIf { song.item.album.isNotBlank() }
    return SongSourcePages(artists, album?.let { SourcePage.DeviceAlbum(it.key).id }, album?.title.orEmpty())
}

/** Finds a song's own pages: a device file's in the library as it is now, a web song's from its id. */
@HiltViewModel
internal class SongSourcePagesViewModel
    @Inject
    constructor(
        private val deviceMusic: DeviceMusic,
    ) : ViewModel() {
        fun pages(track: MusicTrack): Flow<SongSourcePages?> {
            val file = LocalMediaIds.mediaStoreId(track.videoId) ?: return flowOf(webSongPages(track))
            return deviceMusic.library
                .map { deviceSongPages(it, file) }
                .distinctUntilChanged()
                .flowOn(Dispatchers.Default)
        }
    }

/** A song's own pages, or null for a YouTube song and while a device file is still being looked up. */
@Composable
internal fun rememberSongSourcePages(
    track: MusicTrack,
    viewModel: SongSourcePagesViewModel = hiltViewModel(),
): SongSourcePages? {
    val pages = remember(viewModel, track.videoId, track.sourceUrl) { viewModel.pages(track) }
    val found by pages.collectAsStateWithLifecycle(null)
    return found
}

/** Not interested, and Don't recommend the artist when the song names one. */
@Composable
internal fun feedbackRows(
    track: MusicTrack,
    viewModel: MusicPlayerViewModel,
    quickActions: QuickActionsViewModel,
    onDismiss: () -> Unit,
): List<QuickActionRow> {
    val artistName = track.artists.firstOrNull()?.name ?: track.artist
    return listOfNotNull(
        actionRow(
            "not_interested",
            Icons.Outlined.ThumbDown,
            stringResource(R.string.not_interested),
            stringResource(R.string.not_interested_desc),
        ) {
            viewModel.notInterested(track)
            quickActions.announce(R.string.feedback_not_interested_applied, artistName)
            onDismiss()
        },
        // Fork: a file with no artist tag names nobody to stop recommending.
        if (artistName.isNotBlank()) {
            actionRow(
                key = "dont_recommend",
                icon = Icons.Outlined.Block,
                title = stringResource(R.string.dont_recommend_artist, artistName),
                supporting = stringResource(R.string.dont_recommend_artist_desc),
                destructive = true,
            ) {
                viewModel.dontRecommendArtist(track)
                quickActions.announce(R.string.feedback_artist_blocked, artistName)
                onDismiss()
            }
        } else {
            null
        },
    )
}
