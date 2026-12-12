package io.github.aedev.flow.ui.screens.live

import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.navArgument
import io.github.aedev.flow.player.GlobalPlayerState
import io.github.aedev.flow.ui.page
import io.github.aedev.flow.ui.screens.player.VideoPlayerViewModel

/** `live/twitch/<login>` or `live/kick/<slug>`, built by [io.github.aedev.flow.data.live.LiveLinks.route]. */
private const val LIVE_STREAM_ROUTE = "live/{${LiveStreamViewModel.ARG_PLATFORM}}/{${LiveStreamViewModel.ARG_LOGIN}}"

/**
 * The live stream page. A loaded video closes first, as an opened audio file does, so two players
 * never talk over each other; music pauses on its own when the stream takes audio focus.
 */
internal fun NavGraphBuilder.liveStreamRoutes(
    navController: NavHostController,
    playerViewModel: VideoPlayerViewModel,
) {
    page(
        LIVE_STREAM_ROUTE,
        arguments =
            listOf(
                navArgument(LiveStreamViewModel.ARG_PLATFORM) { type = NavType.StringType },
                navArgument(LiveStreamViewModel.ARG_LOGIN) { type = NavType.StringType },
            ),
    ) {
        LaunchedEffect(Unit) {
            if (playerViewModel.uiState.value.cachedVideo != null) GlobalPlayerState.requestDismiss()
        }
        LiveStreamScreen(onBack = { navController.popBackStack() })
    }
}
