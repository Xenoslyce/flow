package io.github.aedev.flow.ui

import androidx.compose.ui.res.stringResource
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import io.github.aedev.flow.R
import io.github.aedev.flow.data.localmedia.toMusicTrack
import io.github.aedev.flow.data.localmedia.toVideo
import io.github.aedev.flow.ui.components.layout.navigation.LOCAL_ALBUM_ROUTE
import io.github.aedev.flow.ui.components.layout.navigation.LOCAL_ARTIST_ROUTE
import io.github.aedev.flow.ui.components.layout.navigation.LOCAL_MEDIA_ROUTE
import io.github.aedev.flow.ui.components.layout.navigation.LOCAL_MEDIA_TAB_ROUTE
import io.github.aedev.flow.ui.components.layout.navigation.LOCAL_MUSIC_MEDIA_ROUTE
import io.github.aedev.flow.ui.components.layout.navigation.localAlbumRoute
import io.github.aedev.flow.ui.components.layout.navigation.localArtistRoute
import io.github.aedev.flow.ui.components.settings.SettingsDestination
import io.github.aedev.flow.ui.components.settings.SettingsTarget
import io.github.aedev.flow.ui.screens.library.LocalAlbumScreen
import io.github.aedev.flow.ui.screens.library.LocalArtistScreen
import io.github.aedev.flow.ui.screens.library.LocalMediaScreen
import io.github.aedev.flow.ui.screens.library.LocalMediaViewModel
import io.github.aedev.flow.ui.screens.library.sharedLocalMediaViewModel
import io.github.aedev.flow.ui.screens.music.sharedMusicPlayerViewModel
import io.github.aedev.flow.ui.screens.player.VideoPlayerViewModel

/** The local media page, opened from Library with a back arrow, and as the Local media tab without one. */
internal fun NavGraphBuilder.localMediaRoutes(
    navController: NavHostController,
    playerViewModel: VideoPlayerViewModel,
    onMusicStarted: () -> Unit,
) {
    listOf(LOCAL_MEDIA_ROUTE, LOCAL_MEDIA_TAB_ROUTE, LOCAL_MUSIC_MEDIA_ROUTE).forEach { route ->
        page(route) {
            val musicPlayerViewModel = sharedMusicPlayerViewModel()
            val localTitle = stringResource(R.string.local_media_title)
            LocalMediaScreen(
                viewModel = sharedLocalMediaViewModel(),
                initialKind =
                    if (route == LOCAL_MUSIC_MEDIA_ROUTE) {
                        io.github.aedev.flow.ui.components.shared.MediaKind.Music
                    } else {
                        io.github.aedev.flow.ui.components.shared.MediaKind.Videos
                    },
                onBackClick = if (route == LOCAL_MEDIA_TAB_ROUTE) null else ({ navController.popBackStack() }),
                onPlayVideos = { items, index, shuffle ->
                    playerViewModel.playPlaylist(items.map { it.toVideo() }, index, localTitle, shuffle)
                },
                onPlayMusic = { tracks, index, shuffle ->
                    val queue = if (shuffle) tracks.shuffled() else tracks
                    val start = if (shuffle) queue.first() else queue[index]
                    musicPlayerViewModel.loadAndPlayTrack(start, queue, localTitle)
                    onMusicStarted()
                },
                onOpenArtistPage = { key -> navController.navigate(localArtistRoute(key)) },
                onOpenAlbumPage = { key -> navController.navigate(localAlbumRoute(key)) },
                onOpenSettings = {
                    navController.navigate("settings?target=${SettingsTarget(SettingsDestination.LOCAL_MEDIA).encode()}")
                },
                onOpenTagRepair = {
                    navController.navigate("settings?target=${SettingsTarget(SettingsDestination.TAG_REPAIR).encode()}")
                },
            )
        }
    }

    listOf(LOCAL_ARTIST_ROUTE, LOCAL_ALBUM_ROUTE).forEach { route ->
        page(route) {
            val key = it.arguments?.getString("key").orEmpty()
            val musicPlayerViewModel = sharedMusicPlayerViewModel()
            val localTitle = stringResource(R.string.local_media_title)
            val onPlay: (io.github.aedev.flow.ui.screens.library.LocalPlayRequest) -> Unit = { request ->
                val tracks = request.songs.map { song -> song.item.toMusicTrack() }
                if (tracks.isNotEmpty()) {
                    musicPlayerViewModel.loadAndPlayTrack(tracks[request.index.coerceIn(tracks.indices)], tracks, localTitle)
                    onMusicStarted()
                }
            }
            if (route == LOCAL_ARTIST_ROUTE) {
                LocalArtistScreen(
                    artistKey = key,
                    onBack = { navController.popBackStack() },
                    onPlay = onPlay,
                    onOpenAlbum = { albumKey -> navController.navigate(localAlbumRoute(albumKey)) },
                    onOpenYouTubeArtist = { channelId -> musicArtistRoute(channelId)?.let { navController.navigate(it) } },
                    onPlayTracks = { track, queue ->
                        musicPlayerViewModel.loadAndPlayTrack(track, queue)
                        onMusicStarted()
                    },
                )
            } else {
                LocalAlbumScreen(
                    albumKey = key,
                    onBack = { navController.popBackStack() },
                    onPlay = onPlay,
                    onOpenArtist = { artistKey -> navController.navigate(localArtistRoute(artistKey)) },
                    onOpenYouTubeAlbum = { albumId -> musicCollectionRoute(albumId)?.let { navController.navigate(it) } },
                )
            }
        }
    }
}
