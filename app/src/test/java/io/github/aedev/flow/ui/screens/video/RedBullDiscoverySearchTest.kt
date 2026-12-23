/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.video.browse.AnantPlayRecipeCatalog
import io.github.aedev.flow.data.video.browse.ProviderCatalogPage
import io.github.aedev.flow.data.video.browse.ProviderCatalogRecord
import io.github.aedev.flow.data.video.browse.RecipePageFetcher
import io.github.aedev.flow.data.video.browse.RedBullCatalogDiscovery
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.VideoCatalogEntry
import io.github.aedev.flow.data.video.browse.VideoCatalogPlayback
import io.github.aedev.flow.data.video.browse.VideoCatalogProvider
import io.github.aedev.flow.data.video.browse.VideoCatalogSource
import io.github.aedev.flow.data.video.browse.VideoEntryAvailability
import io.github.aedev.flow.data.video.browse.VideoEntryFormat
import io.github.aedev.flow.data.video.browse.VideoEntryOrigin
import io.github.aedev.flow.data.video.browse.VideoRecipeInput
import io.github.aedev.flow.data.video.browse.VideoRecipePlaybackRequest
import io.github.aedev.flow.data.video.browse.redBullContentObject
import io.github.aedev.flow.data.video.browse.redBullManifestUrl
import io.github.aedev.flow.data.video.browse.redBullPage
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
class RedBullDiscoverySearchTest {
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
    fun `discovery is lazy cached and merges playable labels and metadata without static duplicates`() =
        runTest(dispatcher) {
            val calls = mutableListOf<Pair<String, String>>()
            val fetcher =
                object : RecipePageFetcher {
                    override fun fetch(url: String): String = error("unexpected one-arg fetch")

                    override fun fetch(
                        recipeId: String,
                        url: String,
                    ): String {
                        calls += recipeId to url
                        return discoveryPage()
                    }
                }
            val discovery = RedBullCatalogDiscovery(fetcher, dispatcher)
            val provider =
                VideoCatalogProvider {
                    ProviderCatalogPage.Loaded(
                        source = VideoCatalogSource.ANANTPLAY_RECIPE,
                        entries = emptyList(),
                    )
                }
            val viewModel = VideoBrowseViewModel(provider, discovery)
            advanceUntilIdle()
            assertThat(calls).isEmpty()

            viewModel.select(VideoBrowseCategory.SPORTS)
            advanceUntilIdle()
            assertThat(calls).isEmpty()

            viewModel.updateQuery("king")
            advanceUntilIdle()
            assertThat(calls).hasSize(1)
            assertThat(calls.single().first).isEqualTo(AnantPlayRecipeCatalog.RECIPE_RED_BULL)

            viewModel.updateQuery("king air")
            viewModel.updateQuery("king air replay")
            advanceUntilIdle()
            assertThat(calls).hasSize(1)

            viewModel.updateQuery("king air")
            advanceUntilIdle()
            assertThat(calls).hasSize(1)

            val results = viewModel.uiState.value.searchResults
            assertThat(results.map { it.primary.key })
                .containsExactly(
                    "486b11526a74:discovered-clip",
                    "486b11526a74:king-air-replay",
                    "486b11526a74:king-air-live",
                )
            val selections = results.flatMap { it.selections }
            assertThat(selections.map(VideoCatalogEntry::key)).containsNoDuplicates()

            val live = results.single { it.primary.key == "486b11526a74:king-air-live" }.primary
            assertThat(live.availability).isEqualTo(VideoEntryAvailability.LIVE)
            assertThat(live.format).isEqualTo(VideoEntryFormat.ORIGINAL_LIVE)
            assertThat(live.origin).isEqualTo(VideoEntryOrigin.ORIGINAL_PROVIDER)
            assertThat(live.playback)
                .isEqualTo(
                    VideoCatalogPlayback.AnantPlayRecipeStream(
                        recipeId = AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                        input = VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, "king-air-live"),
                    ),
                )

            val replay = results.single { it.primary.key == "486b11526a74:king-air-replay" }.primary
            assertThat(replay.availability).isEqualTo(VideoEntryAvailability.PLAYABLE)
            assertThat(replay.format).isEqualTo(VideoEntryFormat.ORIGINAL_REPLAY)
            assertThat(replay.origin).isEqualTo(VideoEntryOrigin.ORIGINAL_PROVIDER)
            assertThat(replay.playback)
                .isInstanceOf(VideoCatalogPlayback.AnantPlayRecipeStream::class.java)

            val clip = results.single { it.primary.key == "486b11526a74:discovered-clip" }.primary
            assertThat(clip.availability).isEqualTo(VideoEntryAvailability.PLAYABLE)
            assertThat(clip.format).isEqualTo(VideoEntryFormat.ORIGINAL_VOD)
            assertThat(clip.playback)
                .isInstanceOf(VideoCatalogPlayback.AnantPlayRecipeStream::class.java)

            viewModel.updateQuery("red bull setlist")
            advanceUntilIdle()
            assertThat(calls).hasSize(1)
            val staticMatches = viewModel.uiState.value.searchResults
            val staticKey = "486b11526a74:red-bull-setlist-2026-chicago-feat-lil-yachty"
            assertThat(staticMatches.flatMap { it.selections }.count { it.key == staticKey }).isEqualTo(1)
            val staticEntry = staticMatches.single { it.primary.key == staticKey }
            assertThat(staticEntry.primary.title).isEqualTo("Red Bull Setlist feat. Lil Yachty")
            assertThat(staticEntry.primary.format).isEqualTo(VideoEntryFormat.ORIGINAL_VOD)
            assertThat(staticEntry.categories).containsExactly(VideoBrowseCategory.TV_SERIES)

            val replayRequest =
                VideoRecipePlaybackRequest(
                    recipeId = AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                    input = VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, "king-air-replay"),
                )
            assertThat(viewModel.prepareRecipePlayback(replayRequest))
                .isEqualTo(replayRequest.copy(expectedContentId = "rrn:content:live-videos:replay1"))
            assertThat(
                viewModel.prepareRecipePlayback(
                    replayRequest.copy(expectedContentId = "rrn:content:live-videos:other"),
                ),
            ).isNull()
            assertThat(
                viewModel.prepareRecipePlayback(
                    VideoRecipePlaybackRequest(
                        recipeId = AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                        input = VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, "king-air-unplayable"),
                    ),
                ),
            ).isNull()
            assertThat(
                viewModel.prepareRecipePlayback(
                    VideoRecipePlaybackRequest(
                        recipeId = AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                        input = VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, "arbitrary-route-id"),
                    ),
                ),
            ).isNull()
            val staticRequest =
                VideoRecipePlaybackRequest(
                    recipeId = AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                    input =
                        VideoRecipeInput.Title(
                            VideoBrowseCategory.TV_SERIES,
                            "red-bull-setlist-2026-chicago-feat-lil-yachty",
                        ),
                )
            assertThat(viewModel.prepareRecipePlayback(staticRequest)).isEqualTo(staticRequest)
        }

    @Test
    fun `discovery failure preserves static search and does not refetch on later keystrokes`() =
        runTest(dispatcher) {
            var calls = 0
            val discovery =
                RedBullCatalogDiscovery(
                    object : RecipePageFetcher {
                        override fun fetch(url: String): String = error("unexpected one-arg fetch")

                        override fun fetch(
                            recipeId: String,
                            url: String,
                        ): String {
                            calls++
                            throw IOException("offline")
                        }
                    },
                    dispatcher,
                )
            val provider =
                VideoCatalogProvider {
                    ProviderCatalogPage.Loaded(
                        source = VideoCatalogSource.ANANTPLAY_RECIPE,
                        entries = emptyList(),
                    )
                }
            val viewModel = VideoBrowseViewModel(provider, discovery)
            advanceUntilIdle()

            viewModel.updateQuery("red bull")
            advanceUntilIdle()
            assertThat(calls).isEqualTo(1)
            val failedState = viewModel.uiState.value
            assertThat(failedState.query).isEqualTo("red bull")
            assertThat(failedState.isSearching).isTrue()
            assertThat(failedState.searchResults.map { it.primary.key })
                .containsAtLeast(
                    "486b11526a74:red-bull-setlist-2026-chicago-feat-lil-yachty",
                    "486b11526a74:planet-zebulon-mixtape",
                    "486b11526a74:red-bull-bc-one-world-final-2026-toronto",
                )

            viewModel.updateQuery("retrostrange")
            advanceUntilIdle()
            assertThat(calls).isEqualTo(1)
            val recoveredState = viewModel.uiState.value
            assertThat(recoveredState.query).isEqualTo("retrostrange")
            assertThat(recoveredState.searchResults.map { it.primary.key })
                .contains("831624d77be4:retrostrange-tv")
        }

    private fun discoveryPage(): String {
        val staticDuplicateId = "rrn:content:videos:staticdup"
        val clipId = "rrn:content:videos:disc1"
        val replayId = "rrn:content:live-videos:replay1"
        val liveId = "rrn:content:live-videos:live1"
        val unplayableId = "rrn:content:videos:unplayable1"
        return redBullPage(
            objects =
                listOf(
                    redBullContentObject(
                        id = staticDuplicateId,
                        slug = "red-bull-setlist-2026-chicago-feat-lil-yachty",
                        title = "Static duplicate should not override",
                        contentType = "clip",
                        playable = true,
                    ),
                    redBullContentObject(
                        id = clipId,
                        slug = "discovered-clip",
                        title = "Discovered King Air Clip",
                        contentType = "clip",
                        playable = true,
                        durationMs = 120_000,
                    ),
                    redBullContentObject(
                        id = replayId,
                        slug = "king-air-replay",
                        title = "King Air Replay",
                        contentType = "live_program",
                        playable = true,
                        badges = listOf("replay_available"),
                    ),
                    redBullContentObject(
                        id = liveId,
                        slug = "king-air-live",
                        title = "King Air Live",
                        contentType = "live_program",
                        playable = true,
                        badges = listOf("on_now"),
                    ),
                    redBullContentObject(
                        id = unplayableId,
                        slug = "king-air-unplayable",
                        title = "King Air Unplayable",
                        contentType = "clip",
                        playable = false,
                    ),
                ),
            manifests =
                listOf(
                    redBullManifestUrl(staticDuplicateId),
                    redBullManifestUrl(clipId),
                    redBullManifestUrl(replayId),
                    redBullManifestUrl(liveId),
                    redBullManifestUrl(unplayableId),
                ),
        )
    }
}
