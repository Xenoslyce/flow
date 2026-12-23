/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.video.browse.ProviderCatalogPage
import io.github.aedev.flow.data.video.browse.VideoBrowseCatalog
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.VideoCatalogEntry
import io.github.aedev.flow.data.video.browse.VideoCatalogProvider
import io.github.aedev.flow.data.video.browse.VideoCatalogSource
import io.github.aedev.flow.data.video.browse.VideoProviderInput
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

@OptIn(ExperimentalCoroutinesApi::class)
class VideoBrowseSearchViewModelTest {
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
    fun `query searches all five recipe categories without provider calls or generic results`() =
        runTest(dispatcher) {
            val inputs = mutableListOf<VideoProviderInput>()
            val provider =
                VideoCatalogProvider { input ->
                    inputs += input
                    val recipe = input as VideoProviderInput.AnantPlayRecipe
                    ProviderCatalogPage.Loaded(
                        source = VideoCatalogSource.YOUTUBE_SEARCH,
                        entries = listOf(entry("${recipe.recipeId}-${recipe.input.category.name}", "Generic Match")),
                    )
                }
            val viewModel = VideoBrowseViewModel(provider)
            advanceUntilIdle()
            val browseInputs = inputs.toList()

            val probes =
                listOf(
                    Triple(VideoBrowseCategory.MOVIES, "mattarella", "855557094dd4:3m50u3f"),
                    Triple(VideoBrowseCategory.ANIME, "beyblade", "video:14jIoizA--c"),
                    Triple(VideoBrowseCategory.TV_SERIES, "bob ross", "video:oh5p5f5_-7A"),
                    Triple(VideoBrowseCategory.LIVE_TV, "retrostrange", "831624d77be4:retrostrange-tv"),
                    Triple(VideoBrowseCategory.SPORTS, "olympic", "video:uJs693eNfuQ"),
                )
            for ((category, query, expectedKey) in probes) {
                viewModel.updateQuery(query)
                val state = viewModel.uiState.value
                assertThat(state.query).isEqualTo(query)
                assertThat(state.isSearching).isTrue()
                assertThat(state.searchResults.any { category in it.categories }).isTrue()
                assertThat(state.searchResults.flatMap { it.selections }.map(VideoCatalogEntry::key))
                    .contains(expectedKey)
            }

            viewModel.updateQuery("generic")
            assertThat(viewModel.uiState.value.searchResults).isEmpty()
            assertThat(inputs).isEqualTo(browseInputs)
        }

    @Test
    fun `category filter narrows recipe search and clear restores browse state`() =
        runTest(dispatcher) {
            var calls = 0
            val provider =
                VideoCatalogProvider { input ->
                    calls++
                    val recipe = input as VideoProviderInput.AnantPlayRecipe
                    ProviderCatalogPage.Loaded(
                        source = VideoCatalogSource.ANANTPLAY_RECIPE,
                        entries = listOf(entry("${recipe.recipeId}-${recipe.input.category.name}", "Browse Title")),
                    )
                }
            val viewModel = VideoBrowseViewModel(provider)
            advanceUntilIdle()
            val callsAfterBrowse = calls
            val selectedBefore = viewModel.uiState.value.selected
            val contentBefore = viewModel.uiState.value.content

            viewModel.updateQuery("red bull")
            val all = viewModel.uiState.value.searchResults
            assertThat(all.map { it.primary.key })
                .containsAtLeast(
                    "486b11526a74:red-bull-setlist-2026-chicago-feat-lil-yachty",
                    "486b11526a74:planet-zebulon-mixtape",
                    "486b11526a74:red-bull-bc-one-world-final-2026-toronto",
                )
            assertThat(all.flatMap { it.categories }.toSet())
                .containsAtLeast(VideoBrowseCategory.TV_SERIES, VideoBrowseCategory.SPORTS)

            viewModel.setSearchCategory(VideoBrowseCategory.SPORTS)
            val sports = viewModel.uiState.value
            assertThat(sports.searchCategory).isEqualTo(VideoBrowseCategory.SPORTS)
            assertThat(sports.searchResults.map { it.primary.key })
                .containsExactly("486b11526a74:red-bull-bc-one-world-final-2026-toronto")
            assertThat(sports.searchResults.all { it.categories == listOf(VideoBrowseCategory.SPORTS) }).isTrue()

            viewModel.setSearchCategory(VideoBrowseCategory.TV_SERIES)
            assertThat(
                viewModel.uiState.value.searchResults
                    .map { it.primary.key },
            ).containsExactly(
                "486b11526a74:red-bull-setlist-2026-chicago-feat-lil-yachty",
                "486b11526a74:planet-zebulon-mixtape",
            ).inOrder()

            viewModel.setSearchCategory(null)
            assertThat(viewModel.uiState.value.searchResults).isEqualTo(all)

            viewModel.setSearchCategory(VideoBrowseCategory.SPORTS)
            viewModel.clearQuery()
            val cleared = viewModel.uiState.value
            assertThat(cleared.query).isEmpty()
            assertThat(cleared.isSearching).isFalse()
            assertThat(cleared.searchCategory).isNull()
            assertThat(cleared.searchResults).isEmpty()
            assertThat(cleared.selected).isEqualTo(selectedBefore)
            assertThat(cleared.content).isEqualTo(contentBefore)
            assertThat(calls).isEqualTo(callsAfterBrowse)
        }

    @Test
    fun `browse category selection keeps query filter and results`() =
        runTest(dispatcher) {
            val provider =
                VideoCatalogProvider { input ->
                    val recipe = input as VideoProviderInput.AnantPlayRecipe
                    ProviderCatalogPage.Loaded(
                        source = VideoCatalogSource.ANANTPLAY_RECIPE,
                        entries = listOf(entry("${recipe.recipeId}-${recipe.input.category.name}", "Browse Title")),
                    )
                }
            val viewModel = VideoBrowseViewModel(provider)
            advanceUntilIdle()

            viewModel.updateQuery("gundam")
            viewModel.setSearchCategory(VideoBrowseCategory.ANIME)
            viewModel.select(VideoBrowseCategory.LIVE_TV)
            assertThat(viewModel.uiState.value.content).isInstanceOf(VideoBrowseContent.Loading::class.java)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertThat(state.selected).isEqualTo(VideoBrowseCategory.LIVE_TV)
            assertThat(state.content).isInstanceOf(VideoBrowseContent.Available::class.java)
            assertThat(state.query).isEqualTo("gundam")
            assertThat(state.searchCategory).isEqualTo(VideoBrowseCategory.ANIME)
            assertThat(state.searchResults.map { it.primary.key }).containsExactly("video:7jLv_j-m8F4")
            assertThat(state.searchResults.all { it.categories == listOf(VideoBrowseCategory.ANIME) }).isTrue()
        }

    @Test
    fun `unmatched query keeps the typed query and reports no results`() =
        runTest(dispatcher) {
            var calls = 0
            val viewModel =
                VideoBrowseViewModel(
                    VideoCatalogProvider {
                        calls++
                        ProviderCatalogPage.Loaded(
                            source = VideoCatalogSource.ANANTPLAY_RECIPE,
                            entries = emptyList(),
                        )
                    },
                )
            advanceUntilIdle()
            val callsAfterBrowse = calls

            viewModel.updateQuery("  Not A Real Approved Title  ")
            val state = viewModel.uiState.value
            assertThat(state.query).isEqualTo("  Not A Real Approved Title  ")
            assertThat(state.isSearching).isTrue()
            assertThat(state.searchResults).isEmpty()
            assertThat(calls).isEqualTo(callsAfterBrowse)
        }

    private fun entry(
        id: String,
        title: String,
    ): VideoCatalogEntry =
        VideoBrowseCatalog.videoEntry(
            Video(
                id = id,
                title = title,
                channelName = "Channel",
                channelId = "c1",
                thumbnailUrl = "",
                duration = 0,
                viewCount = 0,
                uploadDate = "",
            ),
        )
}
