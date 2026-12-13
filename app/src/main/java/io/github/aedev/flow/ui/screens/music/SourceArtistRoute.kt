package io.github.aedev.flow.ui.screens.music

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.R
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.pages.SourceArtistPage
import io.github.aedev.flow.data.music.pages.SourcePage
import io.github.aedev.flow.data.music.pages.SourcePageOrigin
import io.github.aedev.flow.data.recommendation.music.FavouriteArtist
import io.github.aedev.flow.ui.components.music.sheet.LocalMusicMenus
import io.github.aedev.flow.ui.components.shared.ArtworkThumbnail
import io.github.aedev.flow.ui.components.shared.FlowNavRow
import io.github.aedev.flow.utils.formatViewCount

/**
 * Fork: the artist page for an artist of the device library, SoundCloud or Bandcamp, drawn by the
 * same [ArtistPage] YouTube Music's artists use. [onOpenCollection] opens an album, playlist or See
 * all by id, and [onArtistClick] an artist; both take these pages' own ids as well as YouTube's.
 */
@Composable
internal fun SourceArtistRoute(
    page: SourcePage,
    onBackClick: () -> Unit,
    onTrackClick: (MusicTrack, List<MusicTrack>) -> Unit,
    onOpenCollection: (String) -> Unit,
    onArtistClick: (String) -> Unit,
    onStartRadio: (MusicTrack) -> Unit,
    otherSources: ArtistSourcesViewModel,
    viewModel: SourceArtistViewModel = hiltViewModel(),
) {
    LaunchedEffect(page) { viewModel.show(page) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    when (val shown = state) {
        SourceArtistState.Loading -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }

        SourceArtistState.Failed -> {
            ArtistPageError(onBackClick = onBackClick, onRetry = viewModel::retry)
        }

        is SourceArtistState.Shown -> {
            SourceArtistContent(shown.page, onBackClick, onTrackClick, onOpenCollection, onArtistClick, onStartRadio, otherSources)
        }
    }
}

@Composable
private fun SourceArtistContent(
    page: SourceArtistPage,
    onBackClick: () -> Unit,
    onTrackClick: (MusicTrack, List<MusicTrack>) -> Unit,
    onOpenCollection: (String) -> Unit,
    onArtistClick: (String) -> Unit,
    onStartRadio: (MusicTrack) -> Unit,
    otherSources: ArtistSourcesViewModel,
) {
    val details = page.details
    val onDevice = page.origin == SourcePageOrigin.DEVICE
    val sources by otherSources.sources.collectAsStateWithLifecycle()
    val musicMenus = LocalMusicMenus.current
    LaunchedEffect(details.name, page.deviceKey) {
        otherSources.show(
            details.name,
            deviceKey = page.deviceKey,
            findOnYouTube = true,
            bandcampBandId = (SourcePage.parse(details.channelId) as? SourcePage.BandcampArtist)?.bandId,
        )
    }
    val youTube = sources.youTube
    // A device artist has no photo of their own; their YouTube Music photo stands in when the page finds one.
    val photo = youTube?.thumbnailUrl?.takeIf { onDevice && it.isNotBlank() } ?: details.thumbnailUrl
    ArtistPage(
        artistDetails = details.copy(thumbnailUrl = photo, monthlyListenersText = sourceArtistFigures(page)),
        onBackClick = onBackClick,
        onTrackClick = onTrackClick,
        onAlbumClick = { onOpenCollection(it.id) },
        onArtistClick = onArtistClick,
        onFollowClick = null,
        onSeeAllClick = { browseId, _ -> onOpenCollection(browseId) },
        onStartRadio = onStartRadio,
        linkUrl = page.pageUrl.takeIf(String::isNotBlank),
        shelfTitles = sourceShelfTitles(page),
        headerRows =
            if (youTube != null) {
                { youTubeArtistRow(youTube, onArtistClick) }
            } else {
                null
            },
        otherSources = {
            if (onDevice) {
                artistWebShelves(sources, otherSources::loadWeb, onTrackClick, musicMenus::openSong)
            } else {
                // The artist's files sit under a site's page as they do under YouTube Music's.
                deviceAlbumShelf(
                    sources.device,
                    onOpenAlbum = { key -> onOpenCollection(SourcePage.DeviceAlbum(key).id) },
                    onOpenArtist = { key -> onArtistClick(SourcePage.DeviceArtist(key).id) },
                    onTrackClick = onTrackClick,
                )
                deviceSongShelf(sources.device, onTrackClick, musicMenus::openSong)
            }
        },
    )
}

/** The row that opens the artist's YouTube Music page, when one has their name. */
private fun LazyListScope.youTubeArtistRow(
    artist: FavouriteArtist,
    onArtistClick: (String) -> Unit,
) {
    item(key = "youtube_artist", contentType = "youtube_artist") {
        FlowNavRow(
            title = stringResource(R.string.local_open_on_youtube_music),
            supportingText = artist.name,
            onClick = { onArtistClick(artist.id) },
            leadingContent = { ArtworkThumbnail(thumbnailUrl = artist.thumbnailUrl, shape = CircleShape) },
        )
    }
}

/** The hero's figures line: songs on the phone, or SoundCloud followers. */
@Composable
private fun sourceArtistFigures(page: SourceArtistPage): String? =
    when (page.origin) {
        SourcePageOrigin.DEVICE -> {
            pluralStringResource(R.plurals.local_detail_songs, page.songCount, page.songCount)
        }

        SourcePageOrigin.SOUNDCLOUD -> {
            page.followers.takeIf { it > 0 }?.let { stringResource(R.string.source_followers_template, formatViewCount(it)) }
        }

        SourcePageOrigin.BANDCAMP -> {
            null
        }
    }

@Composable
private fun sourceShelfTitles(page: SourceArtistPage): ArtistShelfTitles =
    when (page.origin) {
        SourcePageOrigin.DEVICE -> {
            ArtistShelfTitles(songs = stringResource(R.string.filter_songs))
        }

        SourcePageOrigin.SOUNDCLOUD -> {
            ArtistShelfTitles(songs = stringResource(R.string.source_uploads), featuredOn = stringResource(R.string.tab_playlists))
        }

        SourcePageOrigin.BANDCAMP -> {
            ArtistShelfTitles(songs = page.songsShelfTitle ?: stringResource(R.string.filter_songs))
        }
    }
