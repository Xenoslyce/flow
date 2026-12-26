/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.video.browse.ARTE_CATALOG_HTML
import io.github.aedev.flow.data.video.browse.ARTE_CATALOG_URL
import io.github.aedev.flow.data.video.browse.B98_CATALOG_HTML
import io.github.aedev.flow.data.video.browse.B98_CATALOG_URL
import io.github.aedev.flow.data.video.browse.CINEMATA_CATALOG_JSON
import io.github.aedev.flow.data.video.browse.CINEMATA_CATALOG_URL
import io.github.aedev.flow.data.video.browse.DVIDS_RSS_URL
import io.github.aedev.flow.data.video.browse.DVIDS_RSS_XML
import io.github.aedev.flow.data.video.browse.EEM_CATALOG_HTML
import io.github.aedev.flow.data.video.browse.EEM_CATALOG_URL
import io.github.aedev.flow.data.video.browse.FRAMATUBE_CATALOG_JSON
import io.github.aedev.flow.data.video.browse.FRAMATUBE_CATALOG_URL
import io.github.aedev.flow.data.video.browse.IA_CATALOG_JSON
import io.github.aedev.flow.data.video.browse.IA_SEARCH_URL
import io.github.aedev.flow.data.video.browse.NASA_CATALOG_JSON
import io.github.aedev.flow.data.video.browse.NASA_SEARCH_URL
import io.github.aedev.flow.data.video.browse.NATIVE_FIXED_NOW
import io.github.aedev.flow.data.video.browse.NFAJ_CATALOG_HTML
import io.github.aedev.flow.data.video.browse.NFAJ_CATALOG_URL
import io.github.aedev.flow.data.video.browse.NFB_CATALOG_JSON
import io.github.aedev.flow.data.video.browse.NFB_CATALOG_URL
import io.github.aedev.flow.data.video.browse.NFB_EMPTY_SEARCH_JSON
import io.github.aedev.flow.data.video.browse.NativeFakeFetcher
import io.github.aedev.flow.data.video.browse.NativeProviderCatalogDiscovery
import io.github.aedev.flow.data.video.browse.OKRU_CATALOG_HTML
import io.github.aedev.flow.data.video.browse.OKRU_CATALOG_URL
import io.github.aedev.flow.data.video.browse.OTCS_CATALOG_URL
import io.github.aedev.flow.data.video.browse.OTCS_SCHEDULE_JSON
import io.github.aedev.flow.data.video.browse.ProviderCatalogPage
import io.github.aedev.flow.data.video.browse.RedBullCatalogDiscovery
import io.github.aedev.flow.data.video.browse.TOKY_CATALOG_HTML
import io.github.aedev.flow.data.video.browse.TOKY_CATALOG_URL
import io.github.aedev.flow.data.video.browse.UBU_CATALOG_URL
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.VideoCatalogEntry
import io.github.aedev.flow.data.video.browse.VideoCatalogProvider
import io.github.aedev.flow.data.video.browse.VideoCatalogSource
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

@OptIn(ExperimentalCoroutinesApi::class)
class MediaSearchNoMatchViewModelTest {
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
    fun `alf search after native and red bull discovery keeps an honest empty result`() =
        runTest(dispatcher) {
            val responses =
                mapOf(
                    UBU_CATALOG_URL to misleadingUbuCatalogHtml,
                    DVIDS_RSS_URL to DVIDS_RSS_XML,
                    NFAJ_CATALOG_URL to NFAJ_CATALOG_HTML,
                    CINEMATA_CATALOG_URL to CINEMATA_CATALOG_JSON,
                    ARTE_CATALOG_URL to ARTE_CATALOG_HTML,
                    OKRU_CATALOG_URL to OKRU_CATALOG_HTML,
                    TOKY_CATALOG_URL to TOKY_CATALOG_HTML,
                    B98_CATALOG_URL to B98_CATALOG_HTML,
                    EEM_CATALOG_URL to EEM_CATALOG_HTML,
                    OTCS_CATALOG_URL to OTCS_SCHEDULE_JSON,
                    IA_SEARCH_URL to IA_CATALOG_JSON,
                    NASA_SEARCH_URL to NASA_CATALOG_JSON,
                    NFB_CATALOG_URL to NFB_CATALOG_JSON,
                    FRAMATUBE_CATALOG_URL to FRAMATUBE_CATALOG_JSON,
                    "https://www.redbull.tv/en" to halfDayRedBullPage(),
                )
            val fetcher =
                NativeFakeFetcher { _, url ->
                    if (url.startsWith("https://publicapi.nfb.ca/api/v5/films?query=")) {
                        NFB_EMPTY_SEARCH_JSON
                    } else {
                        responses[url]
                    }
                }
            val nativeDiscovery = NativeProviderCatalogDiscovery(fetcher, dispatcher) { NATIVE_FIXED_NOW }
            val redBullDiscovery = RedBullCatalogDiscovery(fetcher, dispatcher)
            val viewModel =
                VideoBrowseViewModel(
                    provider =
                        VideoCatalogProvider {
                            ProviderCatalogPage.Loaded(
                                source = VideoCatalogSource.ANANTPLAY_RECIPE,
                                entries = emptyList(),
                            )
                        },
                    discovery = redBullDiscovery,
                    nativeDiscovery = nativeDiscovery,
                )
            advanceUntilIdle()

            viewModel.updateQuery("Alf")
            advanceUntilIdle()
            val noMatch = viewModel.uiState.value
            assertThat(noMatch.query).isEqualTo("Alf")
            assertThat(noMatch.isSearching).isTrue()
            assertThat(noMatch.searchResults).isEmpty()
            assertThat(noMatch.searchPartialFailure).isNull()
            assertThat(fetcher.requests.size).isEqualTo(15)

            viewModel.setSearchCategory(VideoBrowseCategory.TV_SERIES)
            viewModel.updateQuery("alf")
            advanceUntilIdle()
            assertThat(viewModel.uiState.value.searchResults).isEmpty()

            viewModel.setSearchCategory(null)
            viewModel.updateQuery("Sofia")
            advanceUntilIdle()
            val sofia = viewModel.uiState.value.searchResults
            assertThat(sofia.map { it.primary.key })
                .contains("486b11526a74:sofia-a-story-of-the-half-day-ticket")
            assertThat(sofia.flatMap { it.selections }.map(VideoCatalogEntry::key)).containsNoDuplicates()
            assertThat(fetcher.requests).hasSize(16)

            viewModel.updateQuery("Zzz not a real title")
            advanceUntilIdle()
            assertThat(viewModel.uiState.value.searchResults).isEmpty()
        }

    private fun halfDayRedBullPage(): String {
        val filmId = "rrn:content:films:2a8e0fcd-aabf-4b1c-a1aa-e2c58e447e82"
        return redBullPage(
            objects =
                listOf(
                    redBullContentObject(
                        id = filmId,
                        slug = "sofia-a-story-of-the-half-day-ticket",
                        title = "Sofia: A Story of the Half-Day Ticket",
                        contentType = "film",
                        durationMs = 3_600_000,
                        subheading = "Resort snowboarding at its finest with Arthur Longo and crew",
                    ),
                ),
            manifests = listOf(redBullManifestUrl(filmId)),
        )
    }

    private val misleadingUbuCatalogHtml =
        """
        <html><body>
          <a href="alferi.html">Pierre Alferi</a>
          <a href="clah.html">Alfred Clah</a>
          <a href="halford.html">Marilyn Halford</a>
          <a href="jarry.html">Alfred Jarry</a>
          <a href="leslie.html">Alfred Leslie</a>
        </body></html>
        """
}
