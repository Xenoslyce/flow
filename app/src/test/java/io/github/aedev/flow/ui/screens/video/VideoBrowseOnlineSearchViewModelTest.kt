/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.video.browse.EpisodeMatchStatus
import io.github.aedev.flow.data.video.browse.EpisodePlaybackFacade
import io.github.aedev.flow.data.video.browse.EpisodePlaybackSourceKind
import io.github.aedev.flow.data.video.browse.EpisodeRouteResponse
import io.github.aedev.flow.data.video.browse.NATIVE_FIXED_NOW
import io.github.aedev.flow.data.video.browse.NativeFakeFetcher
import io.github.aedev.flow.data.video.browse.NativeProviderCatalogDiscovery
import io.github.aedev.flow.data.video.browse.NativeVideoProvider
import io.github.aedev.flow.data.video.browse.OnlineEpisodeRequest
import io.github.aedev.flow.data.video.browse.OnlineHttpClient
import io.github.aedev.flow.data.video.browse.OnlineHttpResponse
import io.github.aedev.flow.data.video.browse.OnlineMediaSearch
import io.github.aedev.flow.data.video.browse.OnlinePlaybackGapReason
import io.github.aedev.flow.data.video.browse.OnlinePlaybackState
import io.github.aedev.flow.data.video.browse.OnlineProviderDefinition
import io.github.aedev.flow.data.video.browse.OnlineProviderDirectory
import io.github.aedev.flow.data.video.browse.ProviderCatalogPage
import io.github.aedev.flow.data.video.browse.ProviderMatchStatus
import io.github.aedev.flow.data.video.browse.ProviderNativeAdapterRegistry
import io.github.aedev.flow.data.video.browse.RecordingRouteFetcher
import io.github.aedev.flow.data.video.browse.SEGMENT_PROBE_BYTES
import io.github.aedev.flow.data.video.browse.VideoBrowseCatalog
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.VideoCatalogEntry
import io.github.aedev.flow.data.video.browse.VideoCatalogProvider
import io.github.aedev.flow.data.video.browse.VideoCatalogSource
import io.github.aedev.flow.data.video.browse.VideoProviderInput
import io.github.aedev.flow.data.video.browse.VideoRecipeInput
import io.github.aedev.flow.data.video.browse.VideoRecipePlaybackRequest
import io.github.aedev.flow.data.video.browse.routeChildPlaylist
import io.github.aedev.flow.data.video.browse.routeGrantJson
import io.github.aedev.flow.data.video.browse.routeMasterPlaylist
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

@OptIn(ExperimentalCoroutinesApi::class)
class VideoBrowseOnlineSearchViewModelTest {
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
    fun `submitted query shows only online movie and series titles and dedupes requests`() =
        runTest(dispatcher) {
            val http =
                RecordingHttpClient { url ->
                    when {
                        url.contains("/catalog/movie/") -> {
                            OnlineHttpResponse(200, searchJson("tt1375666", "movie", "Inception", "2010"))
                        }

                        url.contains("/catalog/series/") -> {
                            OnlineHttpResponse(200, """{"metas":[]}""")
                        }

                        else -> {
                            error("unexpected $url")
                        }
                    }
                }
            val viewModel = viewModel(http, directory = OnlineProviderDirectory(emptyList()))
            advanceUntilIdle()
            viewModel.updateQuery("Inception")
            assertThat(viewModel.uiState.value.onlineSearchState).isEqualTo(OnlineTitleSearchUiState.Idle)

            viewModel.submitSearch()
            assertThat(viewModel.uiState.value.onlineSearchState)
                .isEqualTo(OnlineTitleSearchUiState.Loading("Inception"))
            viewModel.submitSearch()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            val online = state.onlineSearchState as OnlineTitleSearchUiState.Loaded
            assertThat(online.titles.map { it.imdbId }).containsExactly("tt1375666")
            assertThat(online.titles.single().title).isEqualTo("Inception")
            assertThat(
                online.titles
                    .single()
                    .kind.catalogType,
            ).isEqualTo("movie")
            assertThat(online.failures).isEmpty()
            assertThat(state.searchResults).isEmpty()
            assertThat(http.requests).hasSize(2)
            assertThat(http.requests.any { it.contains("/meta/") }).isFalse()

            viewModel.submitSearch()
            advanceUntilIdle()
            assertThat(http.requests).hasSize(2)

            viewModel.updateQuery("")
            assertThat(viewModel.uiState.value.onlineSearchState).isEqualTo(OnlineTitleSearchUiState.Idle)
            assertThat(viewModel.uiState.value.query).isEmpty()
        }

    @Test
    fun `partial failure empty and failed online searches are distinct states with retry`() =
        runTest(dispatcher) {
            var mode = "partial"
            val http =
                RecordingHttpClient { url ->
                    when {
                        mode == "partial" && url.contains("/catalog/movie/") -> {
                            OnlineHttpResponse(200, searchJson("tt1375666", "movie", "Inception", "2010"))
                        }

                        mode == "partial" && url.contains("/catalog/series/") -> {
                            OnlineHttpResponse(503, "down")
                        }

                        mode == "empty" -> {
                            OnlineHttpResponse(200, """{"metas":[]}""")
                        }

                        mode == "failed" -> {
                            throw IOException("offline")
                        }

                        url.contains("/catalog/movie/") -> {
                            OnlineHttpResponse(200, searchJson("tt2265171", "movie", "Gone", "2014"))
                        }

                        else -> {
                            OnlineHttpResponse(200, """{"metas":[]}""")
                        }
                    }
                }
            val viewModel = viewModel(http, directory = OnlineProviderDirectory(emptyList()))
            advanceUntilIdle()
            viewModel.updateQuery("Inception")

            viewModel.submitSearch()
            advanceUntilIdle()
            val partial = viewModel.uiState.value.onlineSearchState as OnlineTitleSearchUiState.Loaded
            assertThat(partial.isPartialFailure).isTrue()
            assertThat(partial.isFailureOnly).isFalse()
            assertThat(partial.isEmpty).isFalse()
            assertThat(partial.titles).hasSize(1)
            assertThat(partial.failures.map { it.operation }).containsExactly("search:series")

            mode = "empty"
            viewModel.updateQuery("Nothing")
            viewModel.submitSearch()
            advanceUntilIdle()
            val empty = viewModel.uiState.value.onlineSearchState as OnlineTitleSearchUiState.Loaded
            assertThat(empty.isEmpty).isTrue()
            assertThat(empty.isPartialFailure).isFalse()
            assertThat(empty.isFailureOnly).isFalse()
            assertThat(empty.titles).isEmpty()
            assertThat(empty.failures).isEmpty()

            mode = "failed"
            viewModel.updateQuery("Gone")
            viewModel.submitSearch()
            advanceUntilIdle()
            val failed = viewModel.uiState.value.onlineSearchState as OnlineTitleSearchUiState.Loaded
            assertThat(failed.isFailureOnly).isTrue()
            assertThat(failed.failures).hasSize(2)
            val requestCount = http.requests.size

            mode = "recovered"
            viewModel.retryOnlineSearch()
            advanceUntilIdle()
            val recovered = viewModel.uiState.value.onlineSearchState as OnlineTitleSearchUiState.Loaded
            assertThat(recovered.titles.map { it.title }).containsExactly("Gone")
            assertThat(recovered.failures).isEmpty()
            assertThat(http.requests.size).isGreaterThan(requestCount)
        }

    @Test
    fun `stale online response cannot replace a newer submitted query`() =
        runTest(dispatcher) {
            val slow = CompletableDeferred<OnlineHttpResponse>()
            val http =
                RecordingHttpClient { url ->
                    when {
                        url.contains("search=Slow") -> {
                            slow.await()
                        }

                        url.contains("/catalog/movie/") -> {
                            OnlineHttpResponse(200, searchJson("tt0000002", "movie", "Fast", "2024"))
                        }

                        else -> {
                            OnlineHttpResponse(200, """{"metas":[]}""")
                        }
                    }
                }
            val viewModel = viewModel(http, directory = OnlineProviderDirectory(emptyList()))
            advanceUntilIdle()
            viewModel.updateQuery("Slow")
            viewModel.submitSearch()
            runCurrent()
            assertThat(http.requests.count { it.contains("search=Slow") }).isEqualTo(2)

            viewModel.updateQuery("Fast")
            assertThat(viewModel.uiState.value.onlineSearchState).isEqualTo(OnlineTitleSearchUiState.Idle)
            viewModel.submitSearch()
            advanceUntilIdle()
            slow.complete(OnlineHttpResponse(200, searchJson("tt0000001", "movie", "Slow", "2020")))
            advanceUntilIdle()

            val online = viewModel.uiState.value.onlineSearchState as OnlineTitleSearchUiState.Loaded
            assertThat(online.query).isEqualTo("Fast")
            assertThat(online.titles.map { it.title }).containsExactly("Fast")
        }

    @Test
    fun `title selection discovers lazily and metadata episodes keep separate evidence`() =
        runTest(dispatcher) {
            val http =
                RecordingHttpClient { url ->
                    when {
                        url == SEARCH_SEVERANCE -> {
                            OnlineHttpResponse(200, searchJson("tt11280740", "series", "Severance", "2022"))
                        }

                        url.contains("/catalog/movie/") -> {
                            OnlineHttpResponse(200, """{"metas":[]}""")
                        }

                        url == DETAIL_SEVERANCE -> {
                            OnlineHttpResponse(200, detailSeriesJson())
                        }

                        url == "https://a.test/tv/95396" -> {
                            OnlineHttpResponse(200, page("Severance | A"))
                        }

                        url == "https://a.test/tv/95396/1/1" -> {
                            OnlineHttpResponse(200, page("Severance Season 1 Episode 1 | A"))
                        }

                        url == "https://a.test/tv/95396/1/2" -> {
                            OnlineHttpResponse(404, "Not Found")
                        }

                        url == "https://a.test/tv/95396/2/1" -> {
                            OnlineHttpResponse(200, page("Severance | A"))
                        }

                        else -> {
                            error("unexpected $url")
                        }
                    }
                }
            val directory =
                OnlineProviderDirectory(
                    listOf(
                        OnlineProviderDefinition(
                            id = "a",
                            name = "Provider A",
                            host = "a.test",
                            seriesPath = "/tv/{tmdb}",
                            episodePath = "/tv/{tmdb}/{season}/{episode}",
                        ),
                    ),
                )
            val viewModel = viewModel(http, directory)
            advanceUntilIdle()
            viewModel.updateQuery("Severance")
            viewModel.submitSearch()
            advanceUntilIdle()
            val loaded = viewModel.uiState.value.onlineSearchState as OnlineTitleSearchUiState.Loaded
            assertThat(http.requests).hasSize(2)

            val title = loaded.titles.single()
            viewModel.selectOnlineTitle(title)
            advanceUntilIdle()
            val titleLookup = viewModel.uiState.value.onlineDiscoveryState as OnlineProviderLookupUiState.Loaded
            assertThat(titleLookup.episode).isNull()
            assertThat(titleLookup.result.title.tmdbId).isEqualTo(95396)
            assertThat(
                titleLookup.result.title.episodes
                    .map { it.season to it.episode },
            ).containsExactly(1 to 1, 1 to 2, 2 to 1)
                .inOrder()
            val provider = titleLookup.providers.single()
            assertThat(provider.status).isEqualTo(ProviderMatchStatus.CONFIRMED)
            assertThat(provider.playback).isEqualTo(OnlinePlaybackState.NOT_RESOLVED)
            assertThat(provider.episode).isNull()
            assertThat(http.requests.count { it == DETAIL_SEVERANCE }).isEqualTo(1)

            viewModel.selectOnlineEpisode(OnlineEpisodeRequest(season = 1, episode = 1))
            advanceUntilIdle()
            val episodeLookup = viewModel.uiState.value.onlineDiscoveryState as OnlineProviderLookupUiState.Loaded
            assertThat(episodeLookup.episode).isEqualTo(OnlineEpisodeRequest(1, 1))
            val episodeProvider = episodeLookup.providers.single()
            assertThat(episodeProvider.status).isEqualTo(ProviderMatchStatus.CONFIRMED)
            assertThat(episodeProvider.playback).isEqualTo(OnlinePlaybackState.NOT_RESOLVED)
            assertThat(episodeProvider.episode?.status).isEqualTo(EpisodeMatchStatus.CONFIRMED)
            assertThat(episodeProvider.episode?.evidence).contains("Season 1 Episode 1")
            assertThat(http.requests.count { it == DETAIL_SEVERANCE }).isEqualTo(1)
            val requestsAfterFirstEpisode = http.requests.size

            viewModel.selectOnlineEpisode(OnlineEpisodeRequest(season = 1, episode = 1))
            advanceUntilIdle()
            assertThat(http.requests.size).isEqualTo(requestsAfterFirstEpisode)

            viewModel.selectOnlineEpisode(OnlineEpisodeRequest(season = 1, episode = 2))
            advanceUntilIdle()
            val missing = viewModel.uiState.value.onlineDiscoveryState as OnlineProviderLookupUiState.Loaded
            assertThat(
                missing.providers
                    .single()
                    .episode
                    ?.status,
            ).isEqualTo(EpisodeMatchStatus.NOT_FOUND)

            viewModel.selectOnlineEpisode(OnlineEpisodeRequest(season = 9, episode = 9))
            advanceUntilIdle()
            val invalid = viewModel.uiState.value.onlineDiscoveryState as OnlineProviderLookupUiState.Loaded
            assertThat(invalid.episode).isEqualTo(OnlineEpisodeRequest(1, 2))
        }

    @Test
    fun `a selected episode plans provider-native playback with a typed play request`() =
        runTest(dispatcher) {
            val http =
                RecordingHttpClient { url ->
                    when {
                        url == "https://v3-cinemeta.strem.io/catalog/series/top/search=Bluey.json" -> {
                            OnlineHttpResponse(
                                200,
                                """{"metas":[{"id":"tt7678620","type":"series","name":"Bluey","releaseInfo":"2018"}]}""",
                            )
                        }

                        url.contains("/catalog/movie/") -> {
                            OnlineHttpResponse(200, """{"metas":[]}""")
                        }

                        url == "https://v3-cinemeta.strem.io/meta/series/tt7678620.json" -> {
                            OnlineHttpResponse(200, blueyDetailJson())
                        }

                        url == "https://arrowtv.test/tv/82728" -> {
                            OnlineHttpResponse(200, page("Bluey | ArrowTV"))
                        }

                        url == "https://arrowtv.test/tv/82728/1/2" -> {
                            OnlineHttpResponse(200, page("Bluey Season 1 Episode 2 | ArrowTV"))
                        }

                        else -> {
                            error("unexpected $url")
                        }
                    }
                }
            val officialHttp =
                RecordingHttpClient { url -> error("unexpected official request $url") }
            val routeFetcher =
                RecordingRouteFetcher { request ->
                    val path = request.url.substringBefore('?')
                    when {
                        path == "https://punkflix.net/tv/82728/1/2.json" -> {
                            EpisodeRouteResponse(
                                200,
                                "application/json",
                                routeGrantJson("Hospital", 438_000, season = 1, episode = 2).toByteArray(),
                            )
                        }

                        path.endsWith("/index.m3u8") -> {
                            EpisodeRouteResponse(200, "application/vnd.apple.mpegurl", routeMasterPlaylist().toByteArray())
                        }

                        path.endsWith(".m3u8") -> {
                            EpisodeRouteResponse(200, "application/json", routeChildPlaylist(44, 438.0 / 44).toByteArray())
                        }

                        else -> {
                            EpisodeRouteResponse(206, "image/jpeg", SEGMENT_PROBE_BYTES)
                        }
                    }
                }
            val directory =
                OnlineProviderDirectory(
                    listOf(
                        OnlineProviderDefinition(
                            id = "arrowtv",
                            name = "ArrowTV",
                            host = "arrowtv.test",
                            seriesPath = "/tv/{tmdb}",
                            episodePath = "/tv/{tmdb}/{season}/{episode}",
                        ),
                    ),
                )
            val facade =
                EpisodePlaybackFacade(
                    http = officialHttp,
                    nativeAdapters = ProviderNativeAdapterRegistry.default(routeFetcher),
                )
            val viewModel = viewModel(http, directory, episodePlayback = facade)
            advanceUntilIdle()
            viewModel.updateQuery("Bluey")
            viewModel.submitSearch()
            advanceUntilIdle()
            val loaded = viewModel.uiState.value.onlineSearchState as OnlineTitleSearchUiState.Loaded

            viewModel.selectOnlineTitle(loaded.titles.single())
            advanceUntilIdle()
            assertThat(routeFetcher.requests).isEmpty()

            viewModel.selectOnlineEpisode(OnlineEpisodeRequest(season = 1, episode = 2))
            advanceUntilIdle()
            val episodeLookup = viewModel.uiState.value.onlineDiscoveryState as OnlineProviderLookupUiState.Loaded
            val plan = episodeLookup.playback.episodePlan
            assertThat(plan).isNotNull()
            assertThat(plan!!.isPlayable).isTrue()
            assertThat(plan.playable!!.source).isEqualTo(EpisodePlaybackSourceKind.PROVIDER_NATIVE)
            assertThat(plan.playable.attribution).isEqualTo("ArrowTV")
            assertThat(plan.officialFallback).isNull()
            assertThat(episodeLookup.playback.episodeRequest).isEqualTo(
                VideoRecipePlaybackRequest(
                    recipeId = "b40c00b8",
                    input =
                        VideoRecipeInput.Episode(
                            category = VideoBrowseCategory.TV_SERIES,
                            titleId = "82728",
                            episodeId = "s1e2",
                            episodeName = "Hospital",
                        ),
                    expectedContentId = "s1e2",
                ),
            )
            assertThat(
                episodeLookup.playback.capabilityGaps.none {
                    it.providerId == "arrowtv" && it.reason == OnlinePlaybackGapReason.NO_NATIVE_PLAYBACK_ADAPTER
                },
            ).isTrue()
            assertThat(officialHttp.requests).isEmpty()
            assertThat(routeFetcher.requests).hasSize(4)

            val request = episodeLookup.playback.episodeRequest!!
            assertThat(viewModel.prepareRecipePlayback(request)).isEqualTo(request)
            val tampered =
                request.copy(
                    input =
                        (request.input as VideoRecipeInput.Episode).copy(
                            episodeName = "Keepy Uppy",
                        ),
                )
            assertThat(viewModel.prepareRecipePlayback(tampered)).isNull()

            viewModel.selectOnlineEpisode(OnlineEpisodeRequest(season = 1, episode = 2))
            advanceUntilIdle()
            assertThat(routeFetcher.requests).hasSize(4)
        }

    @Test
    fun `discovery failure is visible and retryable`() =
        runTest(dispatcher) {
            var failDetail = true
            val http =
                RecordingHttpClient { url ->
                    when {
                        url == SEARCH_SEVERANCE -> {
                            OnlineHttpResponse(200, searchJson("tt11280740", "series", "Severance", "2022"))
                        }

                        url == DETAIL_SEVERANCE -> {
                            if (failDetail) {
                                OnlineHttpResponse(503, "down")
                            } else {
                                OnlineHttpResponse(200, detailSeriesJson())
                            }
                        }

                        url == "https://a.test/tv/95396" -> {
                            OnlineHttpResponse(200, page("Severance | A"))
                        }

                        else -> {
                            OnlineHttpResponse(200, """{"metas":[]}""")
                        }
                    }
                }
            val directory =
                OnlineProviderDirectory(
                    listOf(
                        OnlineProviderDefinition(
                            id = "a",
                            name = "Provider A",
                            host = "a.test",
                            seriesPath = "/tv/{tmdb}",
                        ),
                    ),
                )
            val viewModel = viewModel(http, directory)
            advanceUntilIdle()
            viewModel.updateQuery("Severance")
            viewModel.submitSearch()
            advanceUntilIdle()
            val title =
                (viewModel.uiState.value.onlineSearchState as OnlineTitleSearchUiState.Loaded).titles.single()

            viewModel.selectOnlineTitle(title)
            advanceUntilIdle()
            val failed = viewModel.uiState.value.onlineDiscoveryState as OnlineProviderLookupUiState.Loaded
            assertThat(failed.isFailureOnly).isTrue()
            assertThat(failed.failures.single().operation).isEqualTo("detail:series")

            failDetail = false
            viewModel.retryOnlineDiscovery()
            advanceUntilIdle()
            val recovered = viewModel.uiState.value.onlineDiscoveryState as OnlineProviderLookupUiState.Loaded
            assertThat(recovered.failures).isEmpty()
            assertThat(recovered.providers.single().status).isEqualTo(ProviderMatchStatus.CONFIRMED)
            assertThat(http.requests.count { it == DETAIL_SEVERANCE }).isEqualTo(2)
        }

    @Test
    fun `selected online movie exposes verified native candidate that prepares typed playback`() =
        runTest(dispatcher) {
            val http =
                RecordingHttpClient { url ->
                    when {
                        url.contains("/catalog/movie/") -> {
                            OnlineHttpResponse(200, searchJson("tt1375666", "movie", "Inception", "2010"))
                        }

                        url.contains("/catalog/series/") -> {
                            OnlineHttpResponse(200, """{"metas":[]}""")
                        }

                        url == DETAIL_INCEPTION -> {
                            OnlineHttpResponse(200, detailMovieJson())
                        }

                        else -> {
                            error("unexpected $url")
                        }
                    }
                }
            val nativeFetcher =
                NativeFakeFetcher { recipeId, url ->
                    if (recipeId == NativeVideoProvider.UBU.recipeId && url == "https://ubu.com/film/") {
                        """<html><body><a href="inception.html">Inception</a></body></html>"""
                    } else {
                        null
                    }
                }
            val nativeDiscovery =
                NativeProviderCatalogDiscovery(nativeFetcher, dispatcher) { NATIVE_FIXED_NOW }
            val viewModel =
                viewModel(
                    http = http,
                    directory = OnlineProviderDirectory(emptyList()),
                    nativeDiscovery = nativeDiscovery,
                )
            advanceUntilIdle()
            viewModel.updateQuery("Inception")
            viewModel.submitSearch()
            advanceUntilIdle()
            val title =
                (viewModel.uiState.value.onlineSearchState as OnlineTitleSearchUiState.Loaded).titles.single()

            viewModel.selectOnlineTitle(title)
            advanceUntilIdle()

            val loaded = viewModel.uiState.value.onlineDiscoveryState as OnlineProviderLookupUiState.Loaded
            val candidate = loaded.playback.candidates.single()
            assertThat(candidate.provider).isEqualTo(NativeVideoProvider.UBU)
            assertThat(candidate.request.input)
                .isEqualTo(VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "inception"))
            assertThat(loaded.playback.capabilityGaps.map { it.reason })
                .contains(OnlinePlaybackGapReason.CONTENT_KIND_UNSUPPORTED)
            assertThat(loaded.playback.capabilityGaps.map { it.reason })
                .contains(OnlinePlaybackGapReason.RIGHTS_REVIEW_REQUIRED)

            val prepared = viewModel.prepareRecipePlayback(candidate.request)
            assertThat(prepared).isEqualTo(candidate.request)
            assertThat(
                viewModel.prepareRecipePlayback(candidate.request.copy(expectedContentId = "other")),
            ).isNull()
            assertThat(
                viewModel.prepareRecipePlayback(candidate.request.copy(expectedContentId = null)),
            ).isNotNull()

            val nativeRequests = nativeFetcher.requests.size
            viewModel.selectOnlineTitle(title)
            advanceUntilIdle()
            assertThat(nativeFetcher.requests.size).isEqualTo(nativeRequests)
        }

    private fun viewModel(
        http: OnlineHttpClient,
        directory: OnlineProviderDirectory,
        nativeDiscovery: NativeProviderCatalogDiscovery? = null,
        episodePlayback: EpisodePlaybackFacade? = null,
    ): VideoBrowseViewModel =
        VideoBrowseViewModel(
            provider =
                VideoCatalogProvider { input ->
                    val recipe = input as VideoProviderInput.AnantPlayRecipe
                    ProviderCatalogPage.Loaded(
                        source = VideoCatalogSource.ANANTPLAY_RECIPE,
                        entries =
                            listOf(
                                entry("${recipe.recipeId}-${recipe.input.category.name}-local", "Inception Local"),
                            ),
                    )
                },
            nativeDiscovery = nativeDiscovery,
            onlineSearch = OnlineMediaSearch(http, directory, maxConcurrency = 2),
            episodePlayback = episodePlayback,
        )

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

    private fun searchJson(
        imdbId: String,
        type: String,
        name: String,
        year: String,
    ): String = """{"metas":[{"id":"$imdbId","type":"$type","name":"$name","releaseInfo":"$year"}]}"""

    private fun detailMovieJson(): String =
        """
        {"meta":{"id":"tt1375666","imdb_id":"tt1375666","moviedb_id":27205,"name":"Inception",
        "year":"2010","type":"movie","genres":["Action"],"description":"Dreams"}}
        """.trimIndent()

    private fun detailSeriesJson(): String =
        """
        {"meta":{"id":"tt11280740","imdb_id":"tt11280740","moviedb_id":95396,"name":"Severance",
        "year":"2022","type":"series","videos":[
          {"season":1,"episode":1,"name":"Good News About Hell"},
          {"season":1,"episode":2,"name":"Half Loop"},
          {"season":2,"episode":1,"name":"Hello, Ms. Cobel"}
        ]}}
        """.trimIndent()

    private fun blueyDetailJson(): String =
        """
        {"meta":{"id":"tt7678620","imdb_id":"tt7678620","moviedb_id":82728,"name":"Bluey",
        "year":"2018","type":"series","videos":[
          {"season":1,"episode":1,"name":"Magic Xylophone"},
          {"season":1,"episode":2,"name":"Hospital"}
        ]}}
        """.trimIndent()

    private fun page(title: String): String = """<html><head><title>$title</title></head></html>"""

    private class RecordingHttpClient(
        private val responder: suspend (String) -> OnlineHttpResponse,
    ) : OnlineHttpClient {
        val requests = CopyOnWriteArrayList<String>()

        override suspend fun get(url: String): OnlineHttpResponse {
            requests += url
            return responder(url)
        }
    }

    private companion object {
        const val SEARCH_SEVERANCE =
            "https://v3-cinemeta.strem.io/catalog/series/top/search=Severance.json"
        const val DETAIL_INCEPTION = "https://v3-cinemeta.strem.io/meta/movie/tt1375666.json"
        const val DETAIL_SEVERANCE = "https://v3-cinemeta.strem.io/meta/series/tt11280740.json"
    }
}
