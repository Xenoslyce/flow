package io.github.aedev.flow.ui.screens.live

import android.net.Uri
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.navArgument
import io.github.aedev.flow.data.video.browse.AnantPlayRecipeCatalog
import io.github.aedev.flow.data.video.browse.ArrowTvEpisodeRoute
import io.github.aedev.flow.data.video.browse.NativeVideoProviderRegistry
import io.github.aedev.flow.data.video.browse.RECIPE_KIND_EPISODE
import io.github.aedev.flow.data.video.browse.VerifiedPlaybackPlan
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.VideoCatalogPlayback
import io.github.aedev.flow.data.video.browse.VideoRecipeInput
import io.github.aedev.flow.data.video.browse.VideoRecipePlaybackRequest
import io.github.aedev.flow.data.video.browse.isArrowTvEpisodePosition
import io.github.aedev.flow.data.video.browse.isRedBullContentId
import io.github.aedev.flow.data.video.browse.isSafeArrowTvEpisodeName
import io.github.aedev.flow.data.video.browse.isSafeArrowTvTmdbId
import io.github.aedev.flow.data.video.browse.isSafeNativeExpectedContentId
import io.github.aedev.flow.data.video.browse.isSafeNativeTargetId
import io.github.aedev.flow.data.video.browse.isSafeRedBullStableId
import io.github.aedev.flow.data.video.browse.isSupportedRedBullCategory
import io.github.aedev.flow.data.video.browse.playbackKind
import io.github.aedev.flow.player.GlobalPlayerState
import io.github.aedev.flow.ui.page
import io.github.aedev.flow.ui.screens.player.VideoPlayerViewModel

/** `live/twitch/<login>` or `live/kick/<slug>`, built by [io.github.aedev.flow.data.live.LiveLinks.route]. */
private const val LIVE_STREAM_ROUTE = "live/{${LiveStreamViewModel.ARG_PLATFORM}}/{${LiveStreamViewModel.ARG_LOGIN}}"

/** `live/recipe/<recipeId>/<kind>/<category>/<targetId>` plus optional verified content ID and
 * episode name queries, built by [liveRecipeRoute]. */
private const val LIVE_RECIPE_ROUTE =
    "live/recipe/{${LiveStreamViewModel.ARG_RECIPE_ID}}/{${LiveStreamViewModel.ARG_RECIPE_KIND}}/" +
        "{${LiveStreamViewModel.ARG_RECIPE_CATEGORY}}/{${LiveStreamViewModel.ARG_RECIPE_TARGET}}" +
        "?${LiveStreamViewModel.ARG_RECIPE_EXPECTED_CONTENT_ID}={${LiveStreamViewModel.ARG_RECIPE_EXPECTED_CONTENT_ID}}" +
        "&${LiveStreamViewModel.ARG_RECIPE_EPISODE_NAME}={${LiveStreamViewModel.ARG_RECIPE_EPISODE_NAME}}" +
        "&${LiveStreamViewModel.ARG_RECIPE_FALLBACKS}={${LiveStreamViewModel.ARG_RECIPE_FALLBACKS}}"

internal fun liveRecipeRoute(plan: VerifiedPlaybackPlan): String? = liveRecipeRoute(plan.primary, plan.fallbacks)

internal fun liveRecipeRoute(
    request: VideoRecipePlaybackRequest,
    fallbacks: List<VideoRecipePlaybackRequest>,
): String? {
    val base = buildLiveRecipeRoute(request) ?: return null
    if (fallbacks.isEmpty()) return base
    val encoded = encodeLiveRecipeFallbacks(request, fallbacks) ?: return null
    val separator = if ('?' in base) '&' else '?'
    return "$base$separator${LiveStreamViewModel.ARG_RECIPE_FALLBACKS}=${Uri.encode(encoded)}"
}

internal fun liveRecipeRoute(request: VideoRecipePlaybackRequest): String? = liveRecipeRoute(request, emptyList())

private fun buildLiveRecipeRoute(request: VideoRecipePlaybackRequest): String? {
    if (request.recipeId == ArrowTvEpisodeRoute.RECIPE_ID) {
        return arrowTvEpisodeRoute(request)
    }
    val entry = AnantPlayRecipeCatalog.playableStreamFor(request.recipeId, request.input)
    val input: VideoRecipeInput
    if (entry != null) {
        val stream = entry.playback as? VideoCatalogPlayback.AnantPlayRecipeStream ?: return null
        input = stream.input
    } else {
        val nativeProvider = NativeVideoProviderRegistry.providerForRecipeId(request.recipeId)
        if (nativeProvider != null) {
            if (nativeProvider.rightsReviewRequired) return null
            if (!NativeVideoProviderRegistry.supports(nativeProvider, request.input)) return null
            val target =
                when (val nativeInput = request.input) {
                    is VideoRecipeInput.Title -> nativeInput.titleId
                    is VideoRecipeInput.Live -> nativeInput.eventId
                    is VideoRecipeInput.Episode, is VideoRecipeInput.Browse -> return null
                }
            if (!isSafeNativeTargetId(target)) return null
            val expected = request.expectedContentId?.takeIf(String::isNotBlank) ?: return null
            if (!isSafeNativeExpectedContentId(expected)) return null
            input = request.input
        } else {
            if (request.recipeId != AnantPlayRecipeCatalog.RECIPE_RED_BULL) return null
            val title = request.input as? VideoRecipeInput.Title ?: return null
            if (!isSupportedRedBullCategory(title.category)) return null
            if (!isSafeRedBullStableId(title.titleId)) return null
            val expected = request.expectedContentId?.takeIf(String::isNotBlank) ?: return null
            if (!isRedBullContentId(expected)) return null
            input = title
        }
    }
    val kind = input.playbackKind() ?: return null
    val targetId =
        when (input) {
            is VideoRecipeInput.Title -> input.titleId
            is VideoRecipeInput.Live -> input.eventId
            is VideoRecipeInput.Episode, is VideoRecipeInput.Browse -> return null
        }
    val base =
        "live/recipe/${Uri.encode(request.recipeId)}/${Uri.encode(kind)}/" +
            "${Uri.encode(input.category.name)}/${Uri.encode(targetId)}"
    if (entry != null) return base
    val expected = request.expectedContentId?.takeIf(String::isNotBlank) ?: return null
    return "$base?${LiveStreamViewModel.ARG_RECIPE_EXPECTED_CONTENT_ID}=${Uri.encode(expected)}"
}

/** The ArrowTV episode route: target is the TMDB id, the expected id is the s/e position and
 * the episode name query carries the catalog identity re-confirmed on tap. Never a URL. */
private fun arrowTvEpisodeRoute(request: VideoRecipePlaybackRequest): String? {
    val input = request.input as? VideoRecipeInput.Episode ?: return null
    if (input.category != VideoBrowseCategory.TV_SERIES) return null
    if (!isSafeArrowTvTmdbId(input.titleId)) return null
    if (!isArrowTvEpisodePosition(input.episodeId)) return null
    val episodeName = input.episodeName?.takeIf(String::isNotBlank) ?: return null
    if (!isSafeArrowTvEpisodeName(episodeName)) return null
    return "live/recipe/${Uri.encode(request.recipeId)}/${Uri.encode(RECIPE_KIND_EPISODE)}/" +
        "${Uri.encode(input.category.name)}/${Uri.encode(input.titleId)}" +
        "?${LiveStreamViewModel.ARG_RECIPE_EXPECTED_CONTENT_ID}=${Uri.encode(input.episodeId)}" +
        "&${LiveStreamViewModel.ARG_RECIPE_EPISODE_NAME}=${Uri.encode(episodeName)}"
}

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
    page(
        LIVE_RECIPE_ROUTE,
        arguments =
            listOf(
                navArgument(LiveStreamViewModel.ARG_RECIPE_ID) { type = NavType.StringType },
                navArgument(LiveStreamViewModel.ARG_RECIPE_KIND) { type = NavType.StringType },
                navArgument(LiveStreamViewModel.ARG_RECIPE_CATEGORY) { type = NavType.StringType },
                navArgument(LiveStreamViewModel.ARG_RECIPE_TARGET) { type = NavType.StringType },
                navArgument(LiveStreamViewModel.ARG_RECIPE_EXPECTED_CONTENT_ID) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument(LiveStreamViewModel.ARG_RECIPE_EPISODE_NAME) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument(LiveStreamViewModel.ARG_RECIPE_FALLBACKS) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
    ) {
        LaunchedEffect(Unit) {
            if (playerViewModel.uiState.value.cachedVideo != null) GlobalPlayerState.requestDismiss()
        }
        LiveStreamScreen(
            onBack = { navController.popBackStack() },
            // Fork: switching channel from under the picture replaces this one rather than stacking on it.
            onOpenVideo = { video ->
                navController.popBackStack()
                playerViewModel.playVideo(video)
            },
            onOpenRecipe = { request ->
                liveRecipeRoute(request)?.let { route ->
                    navController.navigate(route) { popUpTo(LIVE_RECIPE_ROUTE) { inclusive = true } }
                }
            },
        )
    }
}
