/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.video.browse.EpisodeMatchStatus
import io.github.aedev.flow.data.video.browse.EpisodePlaybackFacade
import io.github.aedev.flow.data.video.browse.NativeProviderCatalogDiscovery
import io.github.aedev.flow.data.video.browse.NativeVideoProvider
import io.github.aedev.flow.data.video.browse.OnlineEpisodeRequest
import io.github.aedev.flow.data.video.browse.OnlineHttpResponse
import io.github.aedev.flow.data.video.browse.OnlineMediaSearch
import io.github.aedev.flow.data.video.browse.OnlineProviderDefinition
import io.github.aedev.flow.data.video.browse.OnlineProviderDirectory
import io.github.aedev.flow.data.video.browse.ProviderMatchStatus
import io.github.aedev.flow.data.video.browse.ProviderNativeAdapterRegistry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Test
import java.io.IOException
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class VideoBrowseOnlineLookupStagingTest {
    @Test
    fun `title detail is published before provider probe finishes`() =
        runTest {
            val http = blueyHttpClient(detailDelayMs = 20, titlePageDelayMs = 100)
            val state = MutableStateFlow(VideoBrowseUiState(query = "Bluey"))
            val controller =
                VideoBrowseOnlineSearchController(
                    search = OnlineMediaSearch(http, arrowTvDirectory()),
                    scope = this,
                    state = state,
                )

            val title = loadBlueyTitle(controller, state)
            controller.selectTitle(title)
            runCurrent()
            advanceTimeBy(25)
            runCurrent()

            val early = state.value.onlineDiscoveryState
            assertThat(early).isInstanceOf(OnlineProviderLookupUiState.Loading::class.java)
            val loading = early as OnlineProviderLookupUiState.Loading
            assertThat(loading.title.tmdbId).isEqualTo(82728)
            assertThat(loading.title.episodes.map { it.season to it.episode })
                .containsExactly(1 to 1, 1 to 2, 2 to 1)
                .inOrder()
            assertThat(http.requests.count { it == DETAIL_URL }).isEqualTo(1)
            assertThat(http.requests.count { it == TITLE_PAGE_URL }).isEqualTo(1)

            advanceUntilIdle()
            val loaded = state.value.onlineDiscoveryState as OnlineProviderLookupUiState.Loaded
            assertThat(loaded.isPlaybackResolving).isFalse()
            assertThat(loaded.result.title.tmdbId).isEqualTo(82728)
            assertThat(loaded.providers.single().status).isEqualTo(ProviderMatchStatus.CONFIRMED)
        }

    @Test
    fun `episode evidence is published early and planning overlaps native resolution`() =
        runTest {
            val http = blueyHttpClient(detailDelayMs = 1, titlePageDelayMs = 5, episodePageDelayMs = 5)
            val clock = { testScheduler.currentTime }
            val native =
                StagedNativeFetcher(clock) { recipeId ->
                    if (recipeId == NativeVideoProvider.B98.recipeId) 300L else 10L
                }
            val route = StagedRouteFetcher(clock, delayMs = 50L)
            val official = StagedHttpClient { url -> error("unexpected official request $url") }
            val state = MutableStateFlow(VideoBrowseUiState(query = "Bluey"))
            val nativeDiscovery =
                NativeProviderCatalogDiscovery(native, StandardTestDispatcher(testScheduler)) {
                    Instant.parse("2026-06-01T00:00:00Z")
                }
            val facade =
                EpisodePlaybackFacade(
                    http = official,
                    nativeAdapters = ProviderNativeAdapterRegistry.default(route),
                )
            val controller =
                VideoBrowseOnlineSearchController(
                    search = OnlineMediaSearch(http, arrowTvDirectory()),
                    nativeDiscovery = nativeDiscovery,
                    episodePlayback = facade,
                    scope = this,
                    state = state,
                )

            val title = loadBlueyTitle(controller, state)
            controller.selectTitle(title)
            advanceUntilIdle()
            val titleLoaded = state.value.onlineDiscoveryState as OnlineProviderLookupUiState.Loaded
            assertThat(titleLoaded.isPlaybackResolving).isFalse()

            val episodeStart = testScheduler.currentTime
            controller.selectEpisode(OnlineEpisodeRequest(season = 1, episode = 2))
            runCurrent()
            advanceTimeBy(15)
            runCurrent()

            val early = state.value.onlineDiscoveryState as OnlineProviderLookupUiState.Loaded
            assertThat(early.isPlaybackResolving).isTrue()
            assertThat(early.episode).isEqualTo(OnlineEpisodeRequest(season = 1, episode = 2))
            assertThat(
                early.providers
                    .single()
                    .episode
                    ?.status,
            ).isEqualTo(EpisodeMatchStatus.CONFIRMED)
            assertThat(early.playback.episodePlan).isNull()
            assertThat(native.requests).hasSize(1)
            assertThat(native.finishTimes).isEmpty()
            val grantIndex = route.requests.indexOfFirst { it.url.endsWith("/1/2.json") }
            assertThat(grantIndex).isAtLeast(0)
            assertThat(route.requestTimes[grantIndex] - episodeStart).isLessThan(300L)

            advanceUntilIdle()
            val done = state.value.onlineDiscoveryState as OnlineProviderLookupUiState.Loaded
            assertThat(done.isPlaybackResolving).isFalse()
            assertThat(done.playback.episodePlan?.isPlayable).isTrue()
            assertThat(done.playback.episodeRequest).isNotNull()
            val elapsed = testScheduler.currentTime - episodeStart
            assertThat(elapsed).isAtLeast(300L)
            assertThat(elapsed).isLessThan(400L)
            assertThat(native.requests).hasSize(1)
            assertThat(route.requests).hasSize(4)
            assertThat(official.requests).isEmpty()
            assertThat(http.requests.count { it == DETAIL_URL }).isEqualTo(1)
            assertThat(http.requests.count { it == TITLE_PAGE_URL }).isEqualTo(2)
            assertThat(http.requests.count { it == EPISODE_PAGE_URL }).isEqualTo(1)
        }

    @Test
    fun `failing provider is reported while title detail stages early`() =
        runTest {
            val http =
                StagedHttpClient { url ->
                    when {
                        url.contains("/catalog/movie/") -> {
                            OnlineHttpResponse(200, """{"metas":[]}""")
                        }

                        url == SEARCH_URL -> {
                            OnlineHttpResponse(200, blueySearchJson())
                        }

                        url == DETAIL_URL -> {
                            delay(10)
                            OnlineHttpResponse(200, blueyDetailJson())
                        }

                        url.startsWith("https://arrowtv.test/") -> {
                            delay(80)
                            OnlineHttpResponse(200, page("Bluey"))
                        }

                        url.startsWith("https://broken.test/") -> {
                            throw IOException("provider offline")
                        }

                        else -> {
                            error("unexpected $url")
                        }
                    }
                }
            val directory =
                arrowTvDirectory(
                    listOf(
                        OnlineProviderDefinition(
                            id = "broken",
                            name = "Broken",
                            host = "broken.test",
                            seriesPath = "/tv/{tmdb}",
                            episodePath = "/tv/{tmdb}/{season}/{episode}",
                        ),
                    ),
                )
            val state = MutableStateFlow(VideoBrowseUiState(query = "Bluey"))
            val controller =
                VideoBrowseOnlineSearchController(
                    search = OnlineMediaSearch(http, directory),
                    scope = this,
                    state = state,
                )

            val title = loadBlueyTitle(controller, state)
            controller.selectTitle(title)
            runCurrent()
            advanceTimeBy(20)
            runCurrent()

            val early = state.value.onlineDiscoveryState as OnlineProviderLookupUiState.Loading
            assertThat(early.title.tmdbId).isEqualTo(82728)

            advanceUntilIdle()
            val loaded = state.value.onlineDiscoveryState as OnlineProviderLookupUiState.Loaded
            assertThat(loaded.isPlaybackResolving).isFalse()
            val byId = loaded.providers.associateBy { it.providerId }
            assertThat(byId.getValue("arrowtv").status).isEqualTo(ProviderMatchStatus.CONFIRMED)
            assertThat(byId.getValue("broken").status).isEqualTo(ProviderMatchStatus.ERROR)
            assertThat(byId.getValue("broken").detail).isNotNull()
            assertThat(http.requests.count { it == DETAIL_URL }).isEqualTo(1)
            assertThat(http.requests.count { it.startsWith("https://arrowtv.test/") }).isEqualTo(1)
            assertThat(http.requests.count { it.startsWith("https://broken.test/") }).isEqualTo(1)
        }

    @Test
    fun `duplicate provider urls share one fetch and warm lookups add no requests`() =
        runTest {
            val duplicateDirectory =
                OnlineProviderDirectory(
                    listOf(
                        OnlineProviderDefinition(
                            id = "arrowtv",
                            name = "ArrowTV",
                            host = "arrowtv.test",
                            seriesPath = "/tv/{tmdb}",
                            episodePath = "/tv/{tmdb}/{season}/{episode}",
                        ),
                        OnlineProviderDefinition(
                            id = "arrowtv-mirror",
                            name = "ArrowTV mirror",
                            host = "arrowtv.test",
                            seriesPath = "/tv/{tmdb}",
                            episodePath = "/tv/{tmdb}/{season}/{episode}",
                        ),
                    ),
                )
            val http = blueyHttpClient(detailDelayMs = 1, titlePageDelayMs = 5, episodePageDelayMs = 5)
            val state = MutableStateFlow(VideoBrowseUiState(query = "Bluey"))
            val controller =
                VideoBrowseOnlineSearchController(
                    search = OnlineMediaSearch(http, duplicateDirectory),
                    scope = this,
                    state = state,
                )

            val title = loadBlueyTitle(controller, state)
            controller.selectTitle(title)
            advanceUntilIdle()
            val titleLoaded = state.value.onlineDiscoveryState as OnlineProviderLookupUiState.Loaded
            assertThat(titleLoaded.providers.map { it.providerId })
                .containsExactly("arrowtv", "arrowtv-mirror")
                .inOrder()
            assertThat(http.requests.count { it == TITLE_PAGE_URL }).isEqualTo(1)

            controller.selectEpisode(OnlineEpisodeRequest(season = 1, episode = 2))
            advanceUntilIdle()
            val episodeLoaded = state.value.onlineDiscoveryState as OnlineProviderLookupUiState.Loaded
            assertThat(episodeLoaded.providers).hasSize(2)
            assertThat(episodeLoaded.providers.all { it.episode?.status == EpisodeMatchStatus.CONFIRMED }).isTrue()
            assertThat(http.requests.count { it == TITLE_PAGE_URL }).isEqualTo(2)
            assertThat(http.requests.count { it == EPISODE_PAGE_URL }).isEqualTo(1)
            assertThat(http.requests.count { it == DETAIL_URL }).isEqualTo(1)
            val afterCold = http.requests.size

            controller.selectEpisode(OnlineEpisodeRequest(season = 1, episode = 2))
            advanceUntilIdle()
            assertThat(http.requests.size).isEqualTo(afterCold)

            controller.clearSelection()
            controller.selectTitle(title)
            advanceUntilIdle()
            assertThat(http.requests.size).isEqualTo(afterCold)
            val warmTitle = state.value.onlineDiscoveryState as OnlineProviderLookupUiState.Loaded
            assertThat(warmTitle.isPlaybackResolving).isFalse()

            controller.selectEpisode(OnlineEpisodeRequest(season = 1, episode = 2))
            advanceUntilIdle()
            assertThat(http.requests.size).isEqualTo(afterCold)
            val warmEpisode = state.value.onlineDiscoveryState as OnlineProviderLookupUiState.Loaded
            assertThat(warmEpisode.isPlaybackResolving).isFalse()
            assertThat(warmEpisode.episode).isEqualTo(OnlineEpisodeRequest(season = 1, episode = 2))
        }

    @Test
    fun `late detail from a superseded title selection does not replace the newer selection`() =
        runTest {
            val http =
                StagedHttpClient { url ->
                    when {
                        url.contains("/catalog/movie/") -> {
                            OnlineHttpResponse(200, """{"metas":[]}""")
                        }

                        url == SEARCH_URL -> {
                            OnlineHttpResponse(
                                200,
                                """{"metas":[{"id":"tt1111111","type":"series","name":"Bluey","releaseInfo":"2018"},""" +
                                    """{"id":"tt2222222","type":"series","name":"Bluey Two","releaseInfo":"2019"}]}""",
                            )
                        }

                        url == "https://v3-cinemeta.strem.io/meta/series/tt1111111.json" -> {
                            withContext(NonCancellable) { delay(200) }
                            OnlineHttpResponse(200, detailJson("tt1111111", tmdbId = 111, name = "Bluey"))
                        }

                        url == "https://v3-cinemeta.strem.io/meta/series/tt2222222.json" -> {
                            delay(10)
                            OnlineHttpResponse(200, detailJson("tt2222222", tmdbId = 222, name = "Bluey Two"))
                        }

                        url.startsWith("https://arrowtv.test/tv/111") -> {
                            OnlineHttpResponse(200, page("Bluey"))
                        }

                        url.startsWith("https://arrowtv.test/tv/222") -> {
                            OnlineHttpResponse(200, page("Bluey Two"))
                        }

                        else -> {
                            error("unexpected $url")
                        }
                    }
                }
            val state = MutableStateFlow(VideoBrowseUiState(query = "Bluey"))
            val controller =
                VideoBrowseOnlineSearchController(
                    search = OnlineMediaSearch(http, arrowTvDirectory()),
                    scope = this,
                    state = state,
                )

            controller.submitSearch()
            advanceUntilIdle()
            val titles = (state.value.onlineSearchState as OnlineTitleSearchUiState.Loaded).titles
            val first = titles.first { it.imdbId == "tt1111111" }
            val second = titles.first { it.imdbId == "tt2222222" }

            controller.selectTitle(first)
            runCurrent()
            advanceTimeBy(5)
            runCurrent()
            controller.selectTitle(second)
            runCurrent()
            advanceUntilIdle()

            val loaded = state.value.onlineDiscoveryState as OnlineProviderLookupUiState.Loaded
            assertThat(loaded.result.title.imdbId).isEqualTo("tt2222222")
            assertThat(loaded.result.title.tmdbId).isEqualTo(222)
            assertThat(loaded.providers.single().url).isEqualTo("https://arrowtv.test/tv/222")
            assertThat(http.requests.any { it.startsWith("https://arrowtv.test/tv/111") }).isFalse()
        }

    @Test
    fun `cancel while playback is pending clears selection and ignores late results`() =
        runTest {
            val http = blueyHttpClient(detailDelayMs = 1, titlePageDelayMs = 5, episodePageDelayMs = 5)
            val clock = { testScheduler.currentTime }
            val native =
                StagedNativeFetcher(clock) { recipeId ->
                    if (recipeId == NativeVideoProvider.B98.recipeId) 300L else 10L
                }
            val route = StagedRouteFetcher(clock, delayMs = 50L)
            val official = StagedHttpClient { url -> error("unexpected official request $url") }
            val state = MutableStateFlow(VideoBrowseUiState(query = "Bluey"))
            val nativeDiscovery =
                NativeProviderCatalogDiscovery(native, StandardTestDispatcher(testScheduler)) {
                    Instant.parse("2026-06-01T00:00:00Z")
                }
            val facade =
                EpisodePlaybackFacade(
                    http = official,
                    nativeAdapters = ProviderNativeAdapterRegistry.default(route),
                )
            val controller =
                VideoBrowseOnlineSearchController(
                    search = OnlineMediaSearch(http, arrowTvDirectory()),
                    nativeDiscovery = nativeDiscovery,
                    episodePlayback = facade,
                    scope = this,
                    state = state,
                )

            val title = loadBlueyTitle(controller, state)
            controller.selectTitle(title)
            advanceUntilIdle()
            controller.selectEpisode(OnlineEpisodeRequest(season = 1, episode = 2))
            runCurrent()
            advanceTimeBy(15)
            runCurrent()
            val pending = state.value.onlineDiscoveryState as OnlineProviderLookupUiState.Loaded
            assertThat(pending.isPlaybackResolving).isTrue()

            controller.cancel()
            assertThat(state.value.onlineDiscoveryState).isEqualTo(OnlineProviderLookupUiState.Idle)
            assertThat(state.value.selectedOnlineTitleKey).isNull()
            assertThat(state.value.selectedOnlineEpisode).isNull()
            assertThat(state.value.onlineSearchState).isEqualTo(OnlineTitleSearchUiState.Idle)

            advanceUntilIdle()
            assertThat(state.value.onlineDiscoveryState).isEqualTo(OnlineProviderLookupUiState.Idle)
            assertThat(state.value.onlineSearchState).isEqualTo(OnlineTitleSearchUiState.Idle)
            assertThat(state.value.selectedOnlineTitleKey).isNull()
            assertThat(state.value.selectedOnlineEpisode).isNull()
        }

    @Test
    fun `staged episode lookup keeps exact matching and rejects unknown episodes`() =
        runTest {
            val http =
                blueyHttpClient(
                    detailDelayMs = 1,
                    titlePageDelayMs = 5,
                    episodePageDelayMs = 5,
                    episodePageTitle = { season, episode ->
                        if (season == 2 && episode == 1) {
                            "Peppa Season 2 Episode 1"
                        } else {
                            "Bluey Season $season Episode $episode"
                        }
                    },
                )
            val state = MutableStateFlow(VideoBrowseUiState(query = "Bluey"))
            val controller =
                VideoBrowseOnlineSearchController(
                    search = OnlineMediaSearch(http, arrowTvDirectory()),
                    scope = this,
                    state = state,
                )

            val title = loadBlueyTitle(controller, state)
            controller.selectTitle(title)
            advanceUntilIdle()
            controller.selectEpisode(OnlineEpisodeRequest(season = 1, episode = 2))
            advanceUntilIdle()

            val matched = state.value.onlineDiscoveryState as OnlineProviderLookupUiState.Loaded
            assertThat(matched.episode).isEqualTo(OnlineEpisodeRequest(season = 1, episode = 2))
            assertThat(
                matched.providers
                    .single()
                    .episode
                    ?.status,
            ).isEqualTo(EpisodeMatchStatus.CONFIRMED)
            assertThat(http.requests.count { it == EPISODE_PAGE_URL }).isEqualTo(1)

            val requestsBeforeInvalid = http.requests.size
            controller.selectEpisode(OnlineEpisodeRequest(season = 9, episode = 9))
            advanceUntilIdle()
            assertThat(http.requests.size).isEqualTo(requestsBeforeInvalid)
            assertThat(state.value.selectedOnlineEpisode).isEqualTo(OnlineEpisodeRequest(season = 1, episode = 2))

            controller.selectEpisode(OnlineEpisodeRequest(season = 2, episode = 1))
            advanceUntilIdle()
            val mismatched = state.value.onlineDiscoveryState as OnlineProviderLookupUiState.Loaded
            assertThat(mismatched.episode).isEqualTo(OnlineEpisodeRequest(season = 2, episode = 1))
            assertThat(
                mismatched.providers
                    .single()
                    .episode
                    ?.status,
            ).isNotEqualTo(EpisodeMatchStatus.CONFIRMED)
            assertThat(http.requests.count { it == "https://arrowtv.test/tv/82728/2/1" }).isEqualTo(1)
        }
}
