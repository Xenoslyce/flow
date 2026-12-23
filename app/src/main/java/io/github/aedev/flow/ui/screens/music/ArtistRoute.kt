package io.github.aedev.flow.ui.screens.music

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.data.contentfilter.aislist.AiVerdict
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.pages.SourcePage
import io.github.aedev.flow.ui.components.music.sheet.LocalMusicMenus
import io.github.aedev.flow.ui.components.shared.quickactions.sharedQuickActionsViewModel

/** The artist page for [channelId] through its loading and error states, as every shell opens it. */
@Composable
internal fun ArtistRoute(
    channelId: String,
    onBackClick: () -> Unit,
    onTrackClick: (MusicTrack, List<MusicTrack>) -> Unit,
    onAlbumClick: (String) -> Unit,
    onArtistClick: (String) -> Unit,
    onSeeAllClick: (browseId: String, params: String?) -> Unit,
    onPlayWatchPlaylist: suspend (playlistId: String, params: String?) -> Boolean,
    onStartRadio: (MusicTrack) -> Unit,
    musicViewModel: MusicViewModel = sharedMusicViewModel(),
    downloads: ArtistDownloadsViewModel = hiltViewModel(),
    // Fork: the artist's device albums open these; null opens them on the artist and album pages.
    onOpenDeviceAlbum: ((String) -> Unit)? = null,
    onOpenDeviceArtist: ((String) -> Unit)? = null,
    otherSources: ArtistSourcesViewModel = hiltViewModel(),
) {
    // Fork: a device, SoundCloud or Bandcamp artist opens on the same page, read from its own source.
    val sourcePage = remember(channelId) { SourcePage.parse(channelId) }
    if (sourcePage != null) {
        SourceArtistRoute(
            page = sourcePage,
            onBackClick = onBackClick,
            onTrackClick = onTrackClick,
            onOpenCollection = onAlbumClick,
            onArtistClick = onArtistClick,
            onStartRadio = onStartRadio,
            otherSources = otherSources,
        )
        return
    }
    YouTubeArtistRoute(
        channelId,
        onBackClick,
        onTrackClick,
        onAlbumClick,
        onArtistClick,
        onSeeAllClick,
        onPlayWatchPlaylist,
        onStartRadio,
        musicViewModel,
        downloads,
        otherSources,
        onOpenDeviceAlbum = onOpenDeviceAlbum ?: { key -> onAlbumClick(SourcePage.DeviceAlbum(key).id) },
        onOpenDeviceArtist = onOpenDeviceArtist ?: { key -> onArtistClick(SourcePage.DeviceArtist(key).id) },
    )
}

@Composable
private fun YouTubeArtistRoute(
    channelId: String,
    onBackClick: () -> Unit,
    onTrackClick: (MusicTrack, List<MusicTrack>) -> Unit,
    onAlbumClick: (String) -> Unit,
    onArtistClick: (String) -> Unit,
    onSeeAllClick: (browseId: String, params: String?) -> Unit,
    onPlayWatchPlaylist: suspend (playlistId: String, params: String?) -> Boolean,
    onStartRadio: (MusicTrack) -> Unit,
    musicViewModel: MusicViewModel,
    downloads: ArtistDownloadsViewModel,
    otherSources: ArtistSourcesViewModel,
    onOpenDeviceAlbum: (String) -> Unit,
    onOpenDeviceArtist: (String) -> Unit,
) {
    val uiState by musicViewModel.uiState.collectAsStateWithLifecycle()
    val aiMatcher by musicViewModel.aiMatcher.collectAsStateWithLifecycle()
    val downloadProgress by downloads.progress.collectAsStateWithLifecycle()
    val sources by otherSources.sources.collectAsStateWithLifecycle()
    val musicMenus = LocalMusicMenus.current
    val quickActions = sharedQuickActionsViewModel()
    val context = LocalContext.current
    LaunchedEffect(downloads) {
        downloads.messages.collect { quickActions.announce(it.resolve(context), it.undo) }
    }

    LaunchedEffect(channelId) {
        musicViewModel.fetchArtistDetails(channelId)
    }

    // Fork: details asked for another artist (the page before, on the way back) are not this page's.
    if (uiState.isArtistLoading || uiState.artistRequestId != channelId) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
    } else if (uiState.artistLoadFailed) {
        ArtistPageError(
            onBackClick = onBackClick,
            onRetry = { musicViewModel.fetchArtistDetails(channelId) },
        )
    } else {
        uiState.artistDetails?.let { details ->
            LaunchedEffect(details.name) { otherSources.show(details.name, youTubeChannelId = details.channelId) }
            val aiNotice =
                remember(aiMatcher, details.channelId) {
                    val verdict = aiMatcher.artistVerdict(details.channelId)
                    when {
                        verdict == AiVerdict.NONE -> null
                        aiMatcher.isOnMusicList(details.channelId) -> ArtistAiNotice.MUSIC_LIST
                        verdict == AiVerdict.BLOCK -> ArtistAiNotice.CHANNEL_BLOCK_LIST
                        else -> ArtistAiNotice.CHANNEL_WARN_LIST
                    }
                }
            ArtistPage(
                artistDetails = details,
                aiNotice = aiNotice,
                onShowAiArtist = { musicViewModel.showAiArtist(details) },
                downloadedTrackIds = uiState.downloadedTrackIds,
                insights = uiState.artistInsights,
                knownRelatedArtistIds = uiState.knownRelatedArtistIds,
                onBackClick = onBackClick,
                onTrackClick = onTrackClick,
                onAlbumClick = { album -> onAlbumClick(album.id) },
                onArtistClick = onArtistClick,
                onFollowClick = { musicViewModel.toggleFollowArtist(details) },
                onSeeAllClick = onSeeAllClick,
                onPlayWatchPlaylist = onPlayWatchPlaylist,
                onStartRadio = onStartRadio,
                topSongsProgress = downloadProgress[details.channelId],
                onDownloadTopSongs = {
                    downloads.downloadTopSongs(details.channelId, details.topTracks, uiState.downloadedTrackIds)
                },
                otherSources = {
                    artistOtherSources(
                        sources = sources,
                        onOpenDeviceAlbum = onOpenDeviceAlbum,
                        onOpenDeviceArtist = onOpenDeviceArtist,
                        onWebShown = otherSources::loadWeb,
                        onTrackClick = onTrackClick,
                        onTrackMenu = musicMenus::openSong,
                    )
                },
            )
        }
    }
}
