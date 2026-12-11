package io.github.aedev.flow.ui

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import io.github.aedev.flow.R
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

    // Fork: a device artist or album opens on the music artist and album pages now. These routes only
    // forward there, for a back stack saved while they still drew their own pages.
    listOf(LOCAL_ARTIST_ROUTE, LOCAL_ALBUM_ROUTE).forEach { route ->
        composable(route) { entry ->
            val key = entry.arguments?.getString("key").orEmpty()
            LaunchedEffect(key) {
                val target = if (route == LOCAL_ARTIST_ROUTE) localArtistRoute(key) else localAlbumRoute(key)
                navController.navigate(target) { popUpTo(entry.destination.id) { inclusive = true } }
            }
        }
    }
}
