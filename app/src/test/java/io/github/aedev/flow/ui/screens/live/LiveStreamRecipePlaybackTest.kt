/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.live

import android.app.Application
import android.content.Context
import androidx.lifecycle.SavedStateHandle
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.live.LiveChatReader
import io.github.aedev.flow.data.live.LiveSources
import io.github.aedev.flow.data.video.browse.AnantPlayRecipeCatalog
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.VideoEntryAvailability
import io.github.aedev.flow.data.video.browse.VideoEntryFormat
import io.github.aedev.flow.data.video.browse.VideoRecipeFailure
import io.github.aedev.flow.data.video.browse.VideoRecipeInput
import io.github.aedev.flow.data.video.browse.VideoRecipePlaybackRequest
import io.github.aedev.flow.data.video.browse.VideoRecipeResolution
import io.github.aedev.flow.data.video.browse.VideoRecipeResolver
import io.github.aedev.flow.data.video.browse.parseVideoRecipePlaybackRequest
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LiveStreamRecipePlaybackTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `all six approved recipe requests build routes that parse back to the same typed request`() {
        val requests =
            listOf(
                request(AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA, VideoBrowseCategory.MOVIES, "title", "david"),
                request(AnantPlayRecipeCatalog.RECIPE_ULTIMEDIA, VideoBrowseCategory.MOVIES, "title", "3m50u3f"),
                request(
                    AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                    VideoBrowseCategory.TV_SERIES,
                    "title",
                    "red-bull-setlist-2026-chicago-feat-lil-yachty",
                ),
                request(
                    AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                    VideoBrowseCategory.TV_SERIES,
                    "title",
                    "planet-zebulon-mixtape",
                ),
                request(AnantPlayRecipeCatalog.RECIPE_RETROSTRANGE, VideoBrowseCategory.LIVE_TV, "live", "retrostrange-tv"),
                request(
                    AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                    VideoBrowseCategory.SPORTS,
                    "title",
                    "red-bull-bc-one-world-final-2026-toronto",
                ),
            )
        for (item in requests) {
            val route = liveRecipeRoute(item)
            assertThat(route).isNotNull()
            val parts = route!!.removePrefix("live/recipe/").split("/")
            assertThat(parts).hasSize(4)
            val parsed = parseVideoRecipePlaybackRequest(parts[0], parts[1], parts[2], parts[3])
            assertThat(parsed).isEqualTo(item)
        }
        assertThat(liveRecipeRoute(requests.first()))
            .isEqualTo("live/recipe/3e9f606713ef/title/MOVIES/david")
        assertThat(liveRecipeRoute(requests[4]))
            .isEqualTo("live/recipe/831624d77be4/live/LIVE_TV/retrostrange-tv")
    }

    @Test
    fun `route and parser reject unknown or unsupported recipe references`() {
        assertThat(liveRecipeRoute(VideoRecipePlaybackRequest("unknown", VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "david"))))
            .isNull()
        assertThat(
            liveRecipeRoute(
                VideoRecipePlaybackRequest(
                    AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                    VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "david"),
                ),
            ),
        ).isNull()
        assertThat(parseVideoRecipePlaybackRequest("recipe", "title", "MOVIES", "david")).isNull()
        assertThat(parseVideoRecipePlaybackRequest("3e9f606713ef", "episode", "MOVIES", "david")).isNull()
        assertThat(parseVideoRecipePlaybackRequest("3e9f606713ef", "title", "UNKNOWN", "david")).isNull()
        assertThat(parseVideoRecipePlaybackRequest("3e9f606713ef", "title", "MOVIES", " ")).isNull()
    }

    @Test
    fun `recipe failure reports visible error without touching live sources or creating a player`() =
        runTest(dispatcher) {
            val sources = mockk<LiveSources>(relaxed = true)
            val viewModel =
                recipeViewModel(
                    sources = sources,
                    resolver = VideoRecipeResolver { _, _ -> VideoRecipeResolution.Failed(VideoRecipeFailure.INVALID_RESPONSE) },
                )
            advanceUntilIdle()

            assertThat(viewModel.load.value)
                .isEqualTo(LiveLoad.Failed(LiveFailure.INVALID_RESPONSE, isRecipe = true))
            assertThat(viewModel.player).isNull()
            assertThat(viewModel.recipe)
                .isEqualTo(
                    LiveRecipeInfo(
                        title = "David",
                        channelName = "VersusMedia",
                        format = VideoEntryFormat.SHORT_FILM,
                        availability = VideoEntryAvailability.PLAYABLE,
                    ),
                )
            coVerify(exactly = 0) { sources.resolve(any()) }
            coVerify(exactly = 0) { sources.emotes(any()) }
        }

    @Test
    fun `unapproved resolved url is rejected before creating a player or falling back`() =
        runTest(dispatcher) {
            val sources = mockk<LiveSources>(relaxed = true)
            val viewModel =
                recipeViewModel(
                    sources = sources,
                    resolver = { _, _ ->
                        VideoRecipeResolution.Ready("https://evil.example/stream.m3u8")
                    },
                )
            advanceUntilIdle()

            assertThat(viewModel.load.value)
                .isEqualTo(LiveLoad.Failed(LiveFailure.INVALID_RESPONSE, isRecipe = true))
            assertThat(viewModel.player).isNull()
            coVerify(exactly = 0) { sources.resolve(any()) }
            coVerify(exactly = 0) { sources.emotes(any()) }
        }

    @Test
    fun `resolver exception and unknown route fail as recipe errors`() =
        runTest(dispatcher) {
            val throwing =
                recipeViewModel(
                    resolver = { _, _ -> throw IOException("offline") },
                )
            advanceUntilIdle()
            assertThat(throwing.load.value)
                .isEqualTo(LiveLoad.Failed(LiveFailure.NETWORK, isRecipe = true))

            val missing =
                LiveStreamViewModel(
                    savedStateHandle = SavedStateHandle(mapOf(LiveStreamViewModel.ARG_RECIPE_ID to "unknown")),
                    context = mockk<Context>(relaxed = true),
                    sources = mockk<LiveSources>(relaxed = true),
                    chatReader = mockk<LiveChatReader>(relaxed = true),
                    recipeResolver = VideoRecipeResolver { _, _ -> error("must not resolve") },
                )
            advanceUntilIdle()
            assertThat(missing.load.value)
                .isEqualTo(LiveLoad.Failed(LiveFailure.UNAVAILABLE, isRecipe = true))
            assertThat(missing.player).isNull()
        }

    @Test
    fun `late resolver result after retry is ignored`() =
        runTest(dispatcher) {
            val gate = CompletableDeferred<VideoRecipeResolution>()
            var calls = 0
            val resolver =
                VideoRecipeResolver { _, _ ->
                    calls++
                    if (calls == 1) {
                        try {
                            gate.await()
                        } catch (ignored: CancellationException) {
                            // Simulates a resolver that returns a late success despite cancellation.
                        }
                        VideoRecipeResolution.Ready("https://vz-6aea00de-b2b.b-cdn.net/hls/stream.m3u8")
                    } else {
                        VideoRecipeResolution.Failed(VideoRecipeFailure.NOT_FOUND)
                    }
                }
            val viewModel = recipeViewModel(resolver = resolver)
            advanceUntilIdle()
            assertThat(viewModel.load.value).isEqualTo(LiveLoad.Loading)

            viewModel.retry()
            advanceUntilIdle()
            assertThat(calls).isEqualTo(2)
            assertThat(viewModel.load.value).isEqualTo(LiveLoad.Failed(LiveFailure.NOT_FOUND, isRecipe = true))
            assertThat(viewModel.player).isNull()

            gate.complete(VideoRecipeResolution.Ready("https://vz-6aea00de-b2b.b-cdn.net/hls/stream.m3u8"))
            advanceUntilIdle()
            assertThat(viewModel.load.value).isEqualTo(LiveLoad.Failed(LiveFailure.NOT_FOUND, isRecipe = true))
            assertThat(viewModel.player).isNull()
        }

    @Test
    fun `live recipe metadata stays marked live while vod metadata is not`() =
        runTest(dispatcher) {
            val live =
                recipeViewModel(
                    recipeId = AnantPlayRecipeCatalog.RECIPE_RETROSTRANGE,
                    kind = "live",
                    category = VideoBrowseCategory.LIVE_TV.name,
                    targetId = "retrostrange-tv",
                    resolver = { _, _ -> VideoRecipeResolution.Failed(VideoRecipeFailure.NOT_FOUND) },
                )
            advanceUntilIdle()
            assertThat(live.recipe?.isLive).isTrue()
            assertThat(live.recipe?.format).isEqualTo(VideoEntryFormat.ORIGINAL_LIVE)

            val vod =
                recipeViewModel(
                    recipeId = AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                    kind = "title",
                    category = VideoBrowseCategory.SPORTS.name,
                    targetId = "red-bull-bc-one-world-final-2026-toronto",
                    resolver = { _, _ -> VideoRecipeResolution.Failed(VideoRecipeFailure.NOT_FOUND) },
                )
            advanceUntilIdle()
            assertThat(vod.recipe?.isLive).isFalse()
            assertThat(vod.recipe?.format).isEqualTo(VideoEntryFormat.ORIGINAL_REPLAY)
        }

    private fun recipeViewModel(
        sources: LiveSources = mockk(relaxed = true),
        recipeId: String = AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA,
        kind: String = "title",
        category: String = VideoBrowseCategory.MOVIES.name,
        targetId: String = "david",
        resolver: VideoRecipeResolver,
    ): LiveStreamViewModel =
        LiveStreamViewModel(
            savedStateHandle =
                SavedStateHandle(
                    mapOf(
                        LiveStreamViewModel.ARG_RECIPE_ID to recipeId,
                        LiveStreamViewModel.ARG_RECIPE_KIND to kind,
                        LiveStreamViewModel.ARG_RECIPE_CATEGORY to category,
                        LiveStreamViewModel.ARG_RECIPE_TARGET to targetId,
                    ),
                ),
            context = mockk(relaxed = true),
            sources = sources,
            chatReader = mockk(relaxed = true),
            recipeResolver = resolver,
        )

    private fun request(
        recipeId: String,
        category: VideoBrowseCategory,
        kind: String,
        targetId: String,
    ): VideoRecipePlaybackRequest {
        val parsed = parseVideoRecipePlaybackRequest(recipeId, kind, category.name, targetId)
        return checkNotNull(parsed)
    }
}
