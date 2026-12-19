/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.video.browse.AnantPlayRecipeCatalog
import io.github.aedev.flow.data.video.browse.AnantPlayVideoCatalogProvider
import io.github.aedev.flow.data.video.browse.ProviderCatalogPage
import io.github.aedev.flow.data.video.browse.VideoBrowseCatalog
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.VideoCatalogEntry
import io.github.aedev.flow.data.video.browse.VideoCatalogProvider
import io.github.aedev.flow.data.video.browse.VideoCatalogSource
import io.github.aedev.flow.data.video.browse.VideoProviderInput
import io.github.aedev.flow.data.video.browse.VideoProviderUnavailable
import io.github.aedev.flow.data.video.browse.VideoRecipeInput
import io.github.aedev.flow.utils.LoadErrorKind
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
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class VideoBrowseViewModelTest {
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
    fun `default category loads movies from typed recipes only and selecting a category uses its recipes only`() =
        runTest(dispatcher) {
            val inputs = mutableListOf<VideoProviderInput>()
            val provider =
                VideoCatalogProvider { input ->
                    inputs += input
                    val recipe = input as VideoProviderInput.AnantPlayRecipe
                    ProviderCatalogPage.Loaded(
                        source = VideoCatalogSource.ANANTPLAY_RECIPE,
                        entries = listOf(entry("${recipe.recipeId}-${recipe.input.category.name}")),
                    )
                }

            val viewModel = VideoBrowseViewModel(provider)
            advanceUntilIdle()

            assertThat(inputs)
                .containsExactlyElementsIn(
                    AnantPlayRecipeCatalog
                        .recipeIdsFor(VideoBrowseCategory.MOVIES)
                        .map { recipeInput(VideoBrowseCategory.MOVIES, it) },
                ).inOrder()
            assertThat(viewModel.uiState.value.selected).isEqualTo(VideoBrowseCategory.MOVIES)
            val movies = viewModel.uiState.value.content as VideoBrowseContent.Available
            assertThat(movies.source).isEqualTo(VideoCatalogSource.ANANTPLAY_RECIPE)
            assertThat(movies.groups.map { it.primary.key })
                .containsExactlyElementsIn(
                    AnantPlayRecipeCatalog
                        .recipeIdsFor(VideoBrowseCategory.MOVIES)
                        .map { "video:$it-MOVIES" },
                ).inOrder()
            assertThat(movies.entries.map(VideoCatalogEntry::key))
                .containsExactlyElementsIn(movies.groups.map { it.primary.key })

            inputs.clear()
            viewModel.select(VideoBrowseCategory.LIVE_TV)
            advanceUntilIdle()

            assertThat(inputs)
                .containsExactlyElementsIn(
                    AnantPlayRecipeCatalog
                        .recipeIdsFor(VideoBrowseCategory.LIVE_TV)
                        .map { recipeInput(VideoBrowseCategory.LIVE_TV, it) },
                ).inOrder()
            assertThat(viewModel.uiState.value.selected).isEqualTo(VideoBrowseCategory.LIVE_TV)
            assertThat((viewModel.uiState.value.content as VideoBrowseContent.Available).source)
                .isEqualTo(VideoCatalogSource.ANANTPLAY_RECIPE)
        }

    @Test
    fun `all five categories load only approved recipe picks in catalog order`() =
        runTest(dispatcher) {
            val viewModel = VideoBrowseViewModel(AnantPlayVideoCatalogProvider())
            advanceUntilIdle()

            for (category in VideoBrowseCategory.entries) {
                viewModel.select(category)
                advanceUntilIdle()

                val content = viewModel.uiState.value.content as VideoBrowseContent.Available
                assertThat(viewModel.uiState.value.selected).isEqualTo(category)
                assertThat(content.source).isEqualTo(VideoCatalogSource.ANANTPLAY_RECIPE)
                assertThat(content.groups.map { it.primary.key })
                    .containsExactlyElementsIn(expectedKeys(category))
                    .inOrder()
                assertThat(content.groups.all { !it.hasMultipleSelections }).isTrue()
                assertThat(content.partialFailure).isNull()
            }
        }

    @Test
    fun `failed load reports a load error and retry repeats the selected category recipes`() =
        runTest(dispatcher) {
            val movieRecipeCount = AnantPlayRecipeCatalog.recipeIdsFor(VideoBrowseCategory.MOVIES).size
            var attempts = 0
            val provider =
                VideoCatalogProvider {
                    attempts++
                    if (attempts <= movieRecipeCount) {
                        throw IOException("offline")
                    } else {
                        ProviderCatalogPage.Loaded(
                            source = VideoCatalogSource.ANANTPLAY_RECIPE,
                            entries = listOf(entry("v1")),
                        )
                    }
                }

            val viewModel = VideoBrowseViewModel(provider)
            advanceUntilIdle()

            assertThat(attempts).isEqualTo(movieRecipeCount)
            assertThat(viewModel.uiState.value.content).isEqualTo(VideoBrowseContent.Error(LoadErrorKind.OTHER))

            viewModel.retry()
            advanceUntilIdle()

            assertThat(attempts).isEqualTo(movieRecipeCount * 2)
            val content = viewModel.uiState.value.content as VideoBrowseContent.Available
            assertThat(content.groups.map { it.primary.key }).containsExactly("video:v1")
        }

    @Test
    fun `partial recipe failure keeps loaded picks visible with a notice`() =
        runTest(dispatcher) {
            val movieRecipes = AnantPlayRecipeCatalog.recipeIdsFor(VideoBrowseCategory.MOVIES)
            var calls = 0
            val provider =
                VideoCatalogProvider { input ->
                    calls++
                    if (calls == 1) throw IOException("offline")
                    val recipe = input as VideoProviderInput.AnantPlayRecipe
                    ProviderCatalogPage.Loaded(
                        source = VideoCatalogSource.ANANTPLAY_RECIPE,
                        entries = listOf(entry(recipe.recipeId)),
                    )
                }

            val viewModel = VideoBrowseViewModel(provider)
            advanceUntilIdle()

            val content = viewModel.uiState.value.content as VideoBrowseContent.Available
            assertThat(content.partialFailure).isEqualTo(LoadErrorKind.OTHER)
            assertThat(content.groups.map { it.primary.key })
                .containsExactlyElementsIn(movieRecipes.drop(1).map { "video:$it" })
                .inOrder()
        }

    @Test
    fun `unsupported provider state stays explicit`() =
        runTest(dispatcher) {
            val viewModel =
                VideoBrowseViewModel(
                    VideoCatalogProvider {
                        ProviderCatalogPage.Unsupported(VideoProviderUnavailable.PROVIDER_NOT_CONFIGURED)
                    },
                )
            advanceUntilIdle()

            assertThat(viewModel.uiState.value.content)
                .isEqualTo(VideoBrowseContent.Unavailable(VideoProviderUnavailable.PROVIDER_NOT_CONFIGURED))
        }

    @Test
    fun `an empty loaded page is available with no groups so the screen can show its empty state`() =
        runTest(dispatcher) {
            val viewModel =
                VideoBrowseViewModel(
                    VideoCatalogProvider {
                        ProviderCatalogPage.Loaded(
                            source = VideoCatalogSource.ANANTPLAY_RECIPE,
                            entries = emptyList(),
                        )
                    },
                )
            advanceUntilIdle()

            val content = viewModel.uiState.value.content as VideoBrowseContent.Available
            assertThat(content.groups).isEmpty()
            assertThat(content.entries).isEmpty()
        }

    private fun recipeInput(
        category: VideoBrowseCategory,
        recipeId: String,
    ): VideoProviderInput =
        VideoProviderInput.AnantPlayRecipe(
            recipeId = recipeId,
            input = VideoRecipeInput.Browse(category = category, query = ""),
        )

    private fun expectedKeys(category: VideoBrowseCategory): List<String> =
        AnantPlayRecipeCatalog
            .recipeIdsFor(category)
            .flatMap { recipeId ->
                AnantPlayRecipeCatalog.entriesFor(
                    recipeId = recipeId,
                    input = VideoRecipeInput.Browse(category, ""),
                )
            }.map(VideoCatalogEntry::key)

    private fun entry(id: String): VideoCatalogEntry =
        VideoBrowseCatalog.videoEntry(
            Video(
                id = id,
                title = "Title $id",
                channelName = "Channel",
                channelId = "c1",
                thumbnailUrl = "",
                duration = 0,
                viewCount = 0,
                uploadDate = "",
            ),
        )
}
