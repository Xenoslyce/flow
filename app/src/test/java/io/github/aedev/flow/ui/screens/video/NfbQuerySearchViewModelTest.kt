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
import io.github.aedev.flow.data.video.browse.NFB_NEIGHBOURS_JSON
import io.github.aedev.flow.data.video.browse.NFB_NEIGHBOURS_SLUG
import io.github.aedev.flow.data.video.browse.NativeCatalogSearchRequest
import io.github.aedev.flow.data.video.browse.NativeFakeFetcher
import io.github.aedev.flow.data.video.browse.NativeProviderCatalogDiscovery
import io.github.aedev.flow.data.video.browse.NativeVideoProvider
import io.github.aedev.flow.data.video.browse.OKRU_CATALOG_HTML
import io.github.aedev.flow.data.video.browse.OKRU_CATALOG_URL
import io.github.aedev.flow.data.video.browse.OTCS_CATALOG_URL
import io.github.aedev.flow.data.video.browse.OTCS_SCHEDULE_JSON
import io.github.aedev.flow.data.video.browse.ProviderCatalogPage
import io.github.aedev.flow.data.video.browse.RecipePageFetcher
import io.github.aedev.flow.data.video.browse.RecipePageInvalidException
import io.github.aedev.flow.data.video.browse.RecipePageNotFoundException
import io.github.aedev.flow.data.video.browse.TOKY_CATALOG_HTML
import io.github.aedev.flow.data.video.browse.TOKY_CATALOG_URL
import io.github.aedev.flow.data.video.browse.UBU_CATALOG_HTML
import io.github.aedev.flow.data.video.browse.UBU_CATALOG_URL
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.VideoCatalogPlayback
import io.github.aedev.flow.data.video.browse.VideoCatalogProvider
import io.github.aedev.flow.data.video.browse.VideoCatalogSource
import io.github.aedev.flow.data.video.browse.VideoRecipeInput
import io.github.aedev.flow.data.video.browse.nfbSearchUrl
import io.github.aedev.flow.utils.LoadErrorKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class NfbQuerySearchViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun browseResponses(): Map<String, String> =
        mapOf(
            UBU_CATALOG_URL to UBU_CATALOG_HTML,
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
            FRAMATUBE_CATALOG_URL to FRAMATUBE_CATALOG_JSON,
            NFB_CATALOG_URL to NFB_CATALOG_JSON,
        )

    private fun viewModel(discovery: NativeProviderCatalogDiscovery): VideoBrowseViewModel =
        VideoBrowseViewModel(
            provider =
                VideoCatalogProvider {
                    ProviderCatalogPage.Loaded(
                        source = VideoCatalogSource.ANANTPLAY_RECIPE,
                        entries = emptyList(),
                    )
                },
            nativeDiscovery = discovery,
        )

    @Test
    fun `typing a query in app search surfaces an NFB film beyond the first two hundred`() =
        runTest(dispatcher) {
            val url = nfbSearchUrl(NativeCatalogSearchRequest("Neighbours"))!!
            val responses = browseResponses()
            val fetcher =
                NativeFakeFetcher { _, requestUrl ->
                    responses[requestUrl] ?: if (requestUrl == url) NFB_NEIGHBOURS_JSON else null
                }
            val discovery = NativeProviderCatalogDiscovery(fetcher, dispatcher) { NATIVE_FIXED_NOW }
            val viewModel = viewModel(discovery)
            advanceUntilIdle()

            viewModel.updateQuery("Neighbours")
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertThat(state.searchPartialFailure).isNull()
            assertThat(state.searchSource).isEqualTo(VideoCatalogSource.PROVIDER_CATALOG)
            val result =
                state.searchResults.single {
                    it.primary.key == "${NativeVideoProvider.NFB.recipeId}:$NFB_NEIGHBOURS_SLUG"
                }
            assertThat(result.primary.title).isEqualTo("Neighbours")
            assertThat(result.primary.playback)
                .isEqualTo(
                    VideoCatalogPlayback.AnantPlayRecipeStream(
                        recipeId = NativeVideoProvider.NFB.recipeId,
                        input = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, NFB_NEIGHBOURS_SLUG),
                    ),
                )
            assertThat(fetcher.requests.filter { it.first == NativeVideoProvider.NFB.recipeId })
                .containsExactly(NativeVideoProvider.NFB.recipeId to url)
        }

    @Test
    fun `a newer query cancels the older query and keeps the negative result empty`() =
        runTest(dispatcher) {
            val neighboursUrl = nfbSearchUrl(NativeCatalogSearchRequest("Neighbours"))!!
            val negativeUrl = nfbSearchUrl(NativeCatalogSearchRequest("zzqxjsk"))!!
            val browse = browseResponses()
            val delayed =
                mapOf(
                    "Neighbours" to (NFB_NEIGHBOURS_JSON to 5_000L),
                    "zzqxjsk" to (NFB_EMPTY_SEARCH_JSON to 10L),
                )
            val fetcher =
                object : RecipePageFetcher {
                    val requests = mutableListOf<Pair<String, String>>()

                    override fun fetch(url: String): String = throw RecipePageInvalidException()

                    override fun fetch(
                        recipeId: String,
                        url: String,
                    ): String {
                        requests += recipeId to url
                        return browse[url] ?: throw RecipePageNotFoundException()
                    }

                    override suspend fun fetchSuspending(
                        recipeId: String,
                        url: String,
                    ): String {
                        requests += recipeId to url
                        if (url.startsWith("https://publicapi.nfb.ca/api/v5/films?query=")) {
                            val query = url.toHttpUrl().queryParameter("query")!!
                            val (body, delayMs) = delayed[query] ?: throw RecipePageNotFoundException()
                            delay(delayMs)
                            return body
                        }
                        return browse[url] ?: throw RecipePageNotFoundException()
                    }
                }
            val discovery = NativeProviderCatalogDiscovery(fetcher, dispatcher) { NATIVE_FIXED_NOW }
            val viewModel = viewModel(discovery)
            advanceUntilIdle()

            viewModel.updateQuery("Neighbours")
            advanceTimeBy(300)
            runCurrent()
            assertThat(fetcher.requests).contains(NativeVideoProvider.NFB.recipeId to neighboursUrl)

            viewModel.updateQuery("zzqxjsk")
            advanceTimeBy(300)
            runCurrent()
            advanceUntilIdle()

            assertThat(fetcher.requests).contains(NativeVideoProvider.NFB.recipeId to negativeUrl)
            assertThat(fetcher.requests.count { it.second == neighboursUrl }).isEqualTo(1)
            assertThat(
                discovery.cachedSearchPage(
                    NativeVideoProvider.NFB,
                    NativeCatalogSearchRequest("Neighbours"),
                ),
            ).isNull()
            val state = viewModel.uiState.value
            assertThat(state.query).isEqualTo("zzqxjsk")
            assertThat(state.searchResults).isEmpty()
            assertThat(state.searchPartialFailure).isNull()
            assertThat(state.searchLoadingMore).isFalse()
        }

    @Test
    fun `nfb query failure stays isolated and retries only on explicit retry`() =
        runTest(dispatcher) {
            val browse = browseResponses()
            var failNfb = true
            val nfbRequests = mutableListOf<Pair<String, String>>()
            val fetcher =
                object : RecipePageFetcher {
                    val requests = mutableListOf<Pair<String, String>>()

                    override fun fetch(url: String): String = throw RecipePageInvalidException()

                    override fun fetch(
                        recipeId: String,
                        url: String,
                    ): String {
                        requests += recipeId to url
                        return browse[url] ?: throw RecipePageNotFoundException()
                    }

                    override suspend fun fetchSuspending(
                        recipeId: String,
                        url: String,
                    ): String {
                        requests += recipeId to url
                        if (url.startsWith("https://publicapi.nfb.ca/api/v5/films?query=")) {
                            nfbRequests += recipeId to url
                            if (failNfb) throw IOException("offline")
                            return NFB_EMPTY_SEARCH_JSON
                        }
                        return browse[url] ?: throw RecipePageNotFoundException()
                    }
                }
            val discovery = NativeProviderCatalogDiscovery(fetcher, dispatcher) { NATIVE_FIXED_NOW }
            val viewModel = viewModel(discovery)
            advanceUntilIdle()

            viewModel.updateQuery("Alvar")
            advanceUntilIdle()
            val failed = viewModel.uiState.value
            assertThat(failed.searchPartialFailure).isEqualTo(LoadErrorKind.OFFLINE)
            assertThat(failed.searchResults.map { it.primary.key }).contains("e0f55a231399:aalto")
            assertThat(nfbRequests).hasSize(1)
            assertThat(failed.searchLoadingMore).isFalse()

            viewModel.updateQuery("Alvar A")
            advanceUntilIdle()
            assertThat(nfbRequests).hasSize(1)
            val blocked = viewModel.uiState.value
            assertThat(blocked.searchPartialFailure).isEqualTo(LoadErrorKind.OFFLINE)
            assertThat(blocked.searchResults.map { it.primary.key }).contains("e0f55a231399:aalto")

            failNfb = false
            viewModel.retrySearchDiscovery()
            advanceUntilIdle()
            assertThat(nfbRequests).hasSize(2)
            val retried = viewModel.uiState.value
            assertThat(retried.searchPartialFailure).isNull()
            assertThat(retried.searchResults.map { it.primary.key }).contains("e0f55a231399:aalto")
        }

    @Test
    fun `clearing the query cancels the in-flight nfb request and stops loading`() =
        runTest(dispatcher) {
            val neighboursUrl = nfbSearchUrl(NativeCatalogSearchRequest("Neighbours"))!!
            val browse = browseResponses()
            val nfbRequests = mutableListOf<Pair<String, String>>()
            val fetcher =
                object : RecipePageFetcher {
                    override fun fetch(url: String): String = throw RecipePageInvalidException()

                    override fun fetch(
                        recipeId: String,
                        url: String,
                    ): String = browse[url] ?: throw RecipePageNotFoundException()

                    override suspend fun fetchSuspending(
                        recipeId: String,
                        url: String,
                    ): String {
                        if (url.startsWith("https://publicapi.nfb.ca/api/v5/films?query=")) {
                            nfbRequests += recipeId to url
                            delay(5_000)
                            return NFB_NEIGHBOURS_JSON
                        }
                        return browse[url] ?: throw RecipePageNotFoundException()
                    }
                }
            val discovery = NativeProviderCatalogDiscovery(fetcher, dispatcher) { NATIVE_FIXED_NOW }
            val viewModel = viewModel(discovery)
            advanceUntilIdle()

            viewModel.updateQuery("Neighbours")
            advanceTimeBy(300)
            runCurrent()
            assertThat(nfbRequests).containsExactly(NativeVideoProvider.NFB.recipeId to neighboursUrl)
            assertThat(viewModel.uiState.value.searchLoadingMore).isTrue()

            viewModel.clearQuery()
            advanceUntilIdle()

            val cleared = viewModel.uiState.value
            assertThat(cleared.query).isEmpty()
            assertThat(cleared.searchResults).isEmpty()
            assertThat(cleared.searchLoadingMore).isFalse()
            assertThat(cleared.searchPartialFailure).isNull()
            assertThat(
                discovery.cachedSearchPage(
                    NativeVideoProvider.NFB,
                    NativeCatalogSearchRequest("Neighbours"),
                ),
            ).isNull()
        }
}
