/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.live

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.live.LiveChatReader
import io.github.aedev.flow.data.live.LiveSources
import io.github.aedev.flow.data.video.browse.AnantPlayRecipeCatalog
import io.github.aedev.flow.data.video.browse.RecipePageFetcher
import io.github.aedev.flow.data.video.browse.RedBullCatalogDiscovery
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.VideoRecipeInput
import io.github.aedev.flow.data.video.browse.VideoRecipePlaybackRequest
import io.github.aedev.flow.data.video.browse.VideoRecipeResolution
import io.github.aedev.flow.data.video.browse.VideoRecipeResolver
import io.github.aedev.flow.data.video.browse.parseVideoRecipePlaybackRequest
import io.github.aedev.flow.data.video.browse.redBullRevalidationPage
import io.mockk.coVerify
import io.mockk.mockk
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
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class RedBullDiscoveredPlaybackTest {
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
    fun `discovered recipe route carries the exact content id and rejects malformed references`() {
        val contentId = "rrn:content:live-videos:eee"
        val request =
            VideoRecipePlaybackRequest(
                recipeId = AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                input = VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, "slug-e"),
                expectedContentId = contentId,
            )
        val route = checkNotNull(liveRecipeRoute(request))
        val path = route.substringBefore("?")
        assertThat(path).isEqualTo("live/recipe/486b11526a74/title/TV_SERIES/slug-e")
        val rawQuery = route.substringAfter("?", missingDelimiterValue = "")
        assertThat(rawQuery).startsWith("${LiveStreamViewModel.ARG_RECIPE_EXPECTED_CONTENT_ID}=")
        val expected = Uri.decode(rawQuery.substringAfter("="))
        assertThat(expected).isEqualTo(contentId)

        val parts = path.removePrefix("live/recipe/").split("/")
        assertThat(parts).hasSize(4)
        assertThat(parseVideoRecipePlaybackRequest(parts[0], parts[1], parts[2], parts[3], expected))
            .isEqualTo(request)

        assertThat(
            parseVideoRecipePlaybackRequest(
                AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                "title",
                VideoBrowseCategory.TV_SERIES.name,
                "slug-e",
                "",
            ),
        ).isNull()
        assertThat(
            parseVideoRecipePlaybackRequest(
                AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                "title",
                VideoBrowseCategory.TV_SERIES.name,
                "slug-e",
                "https://evil.example/id",
            ),
        ).isNull()
        assertThat(
            parseVideoRecipePlaybackRequest(
                AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                "title",
                VideoBrowseCategory.TV_SERIES.name,
                "red-bull-setlist-2026-chicago-feat-lil-yachty",
                "",
            ),
        ).isEqualTo(
            VideoRecipePlaybackRequest(
                AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                VideoRecipeInput.Title(
                    VideoBrowseCategory.TV_SERIES,
                    "red-bull-setlist-2026-chicago-feat-lil-yachty",
                ),
            ),
        )
        assertThat(liveRecipeRoute(request.copy(expectedContentId = null))).isNull()
        assertThat(liveRecipeRoute(request.copy(expectedContentId = "bad"))).isNull()
        assertThat(
            liveRecipeRoute(
                request.copy(
                    input = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "slug-e"),
                ),
            ),
        ).isNull()
        assertThat(
            liveRecipeRoute(
                request.copy(
                    input = VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, "../slug-e"),
                ),
            ),
        ).isNull()
    }

    @Test
    fun `live owner revalidates discovered record and rejects mismatch not found and non playable`() =
        runTest(dispatcher) {
            val mismatched =
                discoveredViewModel(
                    targetId = "slug-b",
                    expectedContentId = "rrn:content:videos:aaa",
                )
            advanceUntilIdle()
            assertThat(mismatched.viewModel.load.value)
                .isEqualTo(LiveLoad.Failed(LiveFailure.INVALID_RESPONSE, isRecipe = true))
            assertThat(mismatched.viewModel.player).isNull()
            assertThat(mismatched.calls.get()).isEqualTo(1)
            coVerify(exactly = 0) { mismatched.sources.resolve(any()) }

            val missing =
                discoveredViewModel(
                    targetId = "missing-slug",
                    expectedContentId = "rrn:content:videos:bbb",
                )
            advanceUntilIdle()
            assertThat(missing.viewModel.load.value)
                .isEqualTo(LiveLoad.Failed(LiveFailure.NOT_FOUND, isRecipe = true))
            assertThat(missing.viewModel.player).isNull()
            assertThat(missing.calls.get()).isEqualTo(1)

            val unplayable =
                discoveredViewModel(
                    targetId = "slug-a",
                    expectedContentId = "rrn:content:videos:aaa",
                )
            advanceUntilIdle()
            assertThat(unplayable.viewModel.load.value)
                .isEqualTo(LiveLoad.Failed(LiveFailure.INVALID_RESPONSE, isRecipe = true))
            assertThat(unplayable.viewModel.player).isNull()
            assertThat(unplayable.calls.get()).isEqualTo(1)

            val arbitrary =
                discoveredViewModel(
                    targetId = "arbitrary-route-id",
                    expectedContentId = "rrn:content:videos:bbb",
                )
            advanceUntilIdle()
            assertThat(arbitrary.viewModel.load.value)
                .isEqualTo(LiveLoad.Failed(LiveFailure.NOT_FOUND, isRecipe = true))
            assertThat(arbitrary.viewModel.player).isNull()
            assertThat(arbitrary.calls.get()).isEqualTo(1)
        }

    @Test
    fun `discovered playback reports revalidation network refused and invalid responses`() =
        runTest(dispatcher) {
            val offline =
                discoveredViewModel(
                    targetId = "slug-b",
                    expectedContentId = "rrn:content:videos:bbb",
                    fetcher = { _, _ -> throw IOException("offline") },
                )
            advanceUntilIdle()
            assertThat(offline.viewModel.load.value)
                .isEqualTo(LiveLoad.Failed(LiveFailure.NETWORK, isRecipe = true))
            assertThat(offline.viewModel.player).isNull()

            val refused =
                discoveredViewModel(
                    targetId = "slug-b",
                    expectedContentId = "rrn:content:videos:bbb",
                    fetcher = { _, _ ->
                        throw io.github.aedev.flow.data.video.browse
                            .RecipePageRefusedException()
                    },
                )
            advanceUntilIdle()
            assertThat(refused.viewModel.load.value)
                .isEqualTo(LiveLoad.Failed(LiveFailure.REFUSED, isRecipe = true))
            assertThat(refused.viewModel.player).isNull()

            val invalid =
                discoveredViewModel(
                    targetId = "slug-b",
                    expectedContentId = "rrn:content:videos:bbb",
                    fetcher = { _, _ -> "<html>not a catalog</html>" },
                )
            advanceUntilIdle()
            assertThat(invalid.viewModel.load.value)
                .isEqualTo(LiveLoad.Failed(LiveFailure.INVALID_RESPONSE, isRecipe = true))
            assertThat(invalid.viewModel.player).isNull()

            val invalidId =
                discoveredViewModel(
                    targetId = "slug-b",
                    expectedContentId = "not-a-content-id",
                    fetcher = { _, _ -> error("must not fetch") },
                )
            advanceUntilIdle()
            assertThat(invalidId.viewModel.load.value)
                .isEqualTo(LiveLoad.Failed(LiveFailure.UNAVAILABLE, isRecipe = true))
            assertThat(invalidId.viewModel.player).isNull()
            assertThat(invalidId.calls.get()).isEqualTo(0)
        }

    private data class DiscoveredHarness(
        val viewModel: LiveStreamViewModel,
        val sources: LiveSources,
        val calls: AtomicInteger,
    )

    private fun discoveredViewModel(
        targetId: String,
        expectedContentId: String,
        fetcher: ((String, String) -> String)? = null,
    ): DiscoveredHarness {
        val calls = AtomicInteger(0)
        val countingFetcher =
            object : RecipePageFetcher {
                override fun fetch(url: String): String = error("unexpected one-arg fetch")

                override fun fetch(
                    recipeId: String,
                    url: String,
                ): String {
                    calls.incrementAndGet()
                    return if (fetcher != null) fetcher(recipeId, url) else redBullRevalidationPage()
                }
            }
        val discovery = RedBullCatalogDiscovery(countingFetcher, dispatcher)
        val sources = mockk<LiveSources>(relaxed = true)
        val viewModel =
            LiveStreamViewModel(
                savedStateHandle =
                    SavedStateHandle(
                        mapOf(
                            LiveStreamViewModel.ARG_RECIPE_ID to AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                            LiveStreamViewModel.ARG_RECIPE_KIND to "title",
                            LiveStreamViewModel.ARG_RECIPE_CATEGORY to VideoBrowseCategory.TV_SERIES.name,
                            LiveStreamViewModel.ARG_RECIPE_TARGET to targetId,
                            LiveStreamViewModel.ARG_RECIPE_EXPECTED_CONTENT_ID to expectedContentId,
                        ),
                    ),
                context = mockk<Context>(relaxed = true),
                sources = sources,
                chatReader = mockk<LiveChatReader>(relaxed = true),
                recipeResolver =
                    VideoRecipeResolver { _, _ ->
                        error("discovered playback must not use the static resolver")
                    },
                catalogDiscovery = discovery,
            )
        return DiscoveredHarness(viewModel, sources, calls)
    }
}
