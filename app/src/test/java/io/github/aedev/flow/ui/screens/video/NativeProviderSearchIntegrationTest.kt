/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.video.browse.ARTE_CATALOG_HTML
import io.github.aedev.flow.data.video.browse.ARTE_CATALOG_URL
import io.github.aedev.flow.data.video.browse.DVIDS_RSS_URL
import io.github.aedev.flow.data.video.browse.DVIDS_RSS_XML
import io.github.aedev.flow.data.video.browse.EEM_CATALOG_HTML
import io.github.aedev.flow.data.video.browse.EEM_CATALOG_URL
import io.github.aedev.flow.data.video.browse.EEM_TITLE_ID
import io.github.aedev.flow.data.video.browse.NATIVE_FIXED_NOW
import io.github.aedev.flow.data.video.browse.NativeFakeFetcher
import io.github.aedev.flow.data.video.browse.NativeProviderCatalogDiscovery
import io.github.aedev.flow.data.video.browse.NativeVideoProvider
import io.github.aedev.flow.data.video.browse.OKRU_CATALOG_HTML
import io.github.aedev.flow.data.video.browse.OKRU_CATALOG_URL
import io.github.aedev.flow.data.video.browse.OTCS_CATALOG_URL
import io.github.aedev.flow.data.video.browse.OTCS_SCHEDULE_JSON
import io.github.aedev.flow.data.video.browse.ProviderCatalogPage
import io.github.aedev.flow.data.video.browse.UBU_CATALOG_HTML
import io.github.aedev.flow.data.video.browse.UBU_CATALOG_URL
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.VideoCatalogEntry
import io.github.aedev.flow.data.video.browse.VideoCatalogPlayback
import io.github.aedev.flow.data.video.browse.VideoCatalogProvider
import io.github.aedev.flow.data.video.browse.VideoCatalogSource
import io.github.aedev.flow.data.video.browse.VideoEntryAvailability
import io.github.aedev.flow.data.video.browse.VideoEntryFormat
import io.github.aedev.flow.data.video.browse.VideoRecipeInput
import io.github.aedev.flow.data.video.browse.VideoRecipePlaybackRequest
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
class NativeProviderSearchIntegrationTest {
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
    fun `native provider catalogs fetch once on explicit search with partial failure and retry`() =
        runTest(dispatcher) {
            val responses =
                HashMap<String, String>().apply {
                    put(UBU_CATALOG_URL, UBU_CATALOG_HTML)
                    put(OKRU_CATALOG_URL, OKRU_CATALOG_HTML)
                    put(EEM_CATALOG_URL, EEM_CATALOG_HTML)
                    put(OTCS_CATALOG_URL, OTCS_SCHEDULE_JSON)
                }
            val fetcher =
                NativeFakeFetcher { _, url ->
                    responses[url] ?: throw IOException("offline")
                }
            val discovery = NativeProviderCatalogDiscovery(fetcher, dispatcher) { NATIVE_FIXED_NOW }
            val viewModel =
                VideoBrowseViewModel(
                    VideoCatalogProvider {
                        ProviderCatalogPage.Loaded(
                            source = VideoCatalogSource.ANANTPLAY_RECIPE,
                            entries = emptyList(),
                        )
                    },
                    nativeDiscovery = discovery,
                )
            advanceUntilIdle()
            assertThat(fetcher.requests).isEmpty()

            viewModel.updateQuery("Alvar")
            advanceUntilIdle()
            assertThat(fetcher.requests).hasSize(NativeVideoProvider.entries.size)
            val alvar = viewModel.uiState.value
            assertThat(alvar.searchSource).isEqualTo(VideoCatalogSource.PROVIDER_CATALOG)
            assertThat(alvar.searchPartialFailure).isNotNull()
            assertThat(alvar.searchResults.map { it.primary.key }).contains("e0f55a231399:aalto")
            val ubu = alvar.searchResults.single { it.primary.key == "e0f55a231399:aalto" }.primary
            assertThat(ubu.title).isEqualTo("Alvar Aalto & Technology")
            assertThat(ubu.availability).isEqualTo(VideoEntryAvailability.PLAYABLE)
            assertThat(ubu.format).isEqualTo(VideoEntryFormat.OFFICIAL_FILM)
            assertThat(ubu.playback)
                .isEqualTo(
                    VideoCatalogPlayback.AnantPlayRecipeStream(
                        recipeId = NativeVideoProvider.UBU.recipeId,
                        input = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "aalto"),
                    ),
                )

            viewModel.updateQuery("Alvar A")
            advanceUntilIdle()
            assertThat(fetcher.requests).hasSize(NativeVideoProvider.entries.size)

            viewModel.updateQuery("Happy New Year")
            advanceUntilIdle()
            assertThat(fetcher.requests).hasSize(NativeVideoProvider.entries.size)
            val eem =
                viewModel.uiState.value.searchResults
                    .single()
                    .primary
            assertThat(eem.key).isEqualTo("37453dd9e1d0:$EEM_TITLE_ID")
            assertThat(eem.availability).isEqualTo(VideoEntryAvailability.UNAVAILABLE)
            assertThat(eem.format).isEqualTo(VideoEntryFormat.METADATA_ONLY)
            assertThat(eem.playback).isEqualTo(VideoCatalogPlayback.Unavailable)

            viewModel.updateQuery("Alvar")
            advanceUntilIdle()
            val loadedProviders =
                setOf(
                    NativeVideoProvider.UBU,
                    NativeVideoProvider.OK_RU,
                    NativeVideoProvider.EASTERN_EUROPEAN_MOVIES,
                    NativeVideoProvider.OTCS,
                )
            val failedProviders = NativeVideoProvider.entries.filterNot { it in loadedProviders }
            responses[DVIDS_RSS_URL] = DVIDS_RSS_XML
            responses[ARTE_CATALOG_URL] = ARTE_CATALOG_HTML
            fetcher.requests.clear()
            viewModel.retrySearchDiscovery()
            advanceUntilIdle()
            assertThat(fetcher.requests).hasSize(failedProviders.size)
            assertThat(fetcher.requests.map { it.first }.toSet())
                .containsExactlyElementsIn(failedProviders.map { it.recipeId })
            assertThat(viewModel.uiState.value.searchPartialFailure).isNotNull()

            fetcher.requests.clear()
            viewModel.updateQuery("Defense")
            advanceUntilIdle()
            assertThat(fetcher.requests).isEmpty()
            val defense = viewModel.uiState.value.searchResults
            assertThat(defense.map { it.primary.key }).contains("fb354ce4e77d:12345")
            assertThat(
                viewModel.uiState.value.searchResults
                    .flatMap { it.selections }
                    .map(VideoCatalogEntry::key),
            ).containsNoDuplicates()

            val ubuRequest =
                VideoRecipePlaybackRequest(
                    recipeId = NativeVideoProvider.UBU.recipeId,
                    input = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "aalto"),
                )
            assertThat(viewModel.prepareRecipePlayback(ubuRequest))
                .isEqualTo(ubuRequest.copy(expectedContentId = "aalto"))
            assertThat(
                viewModel.prepareRecipePlayback(ubuRequest.copy(expectedContentId = "other")),
            ).isNull()
            assertThat(
                viewModel.prepareRecipePlayback(
                    VideoRecipePlaybackRequest(
                        NativeVideoProvider.UBU.recipeId,
                        VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "missing"),
                    ),
                ),
            ).isNull()
            assertThat(
                viewModel.prepareRecipePlayback(
                    VideoRecipePlaybackRequest(
                        NativeVideoProvider.EASTERN_EUROPEAN_MOVIES.recipeId,
                        VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, EEM_TITLE_ID),
                    ),
                ),
            ).isNull()
            assertThat(
                viewModel.prepareRecipePlayback(
                    VideoRecipePlaybackRequest(
                        NativeVideoProvider.ARTE.recipeId,
                        VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "unknown"),
                    ),
                ),
            ).isNull()

            viewModel.clearQuery()
            val cleared = viewModel.uiState.value
            assertThat(cleared.searchSource).isEqualTo(VideoCatalogSource.ANANTPLAY_RECIPE)
            assertThat(cleared.searchPartialFailure).isNull()
            assertThat(cleared.searchResults).isEmpty()
        }
}
