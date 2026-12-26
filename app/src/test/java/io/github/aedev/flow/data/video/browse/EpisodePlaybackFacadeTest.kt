/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.IOException

class EpisodePlaybackFacadeTest {
    private fun matchedArrowTv(): OnlineProviderMatch =
        OnlineProviderMatch(
            providerId = "arrowtv",
            providerName = "ArrowTV",
            host = "arrowtv.net",
            url = "https://arrowtv.net/tv/4658",
            status = ProviderMatchStatus.UNVERIFIED_TEMPLATE,
            episode =
                OnlineEpisodeMatch(
                    request = OnlineEpisodeRequest(1, 1),
                    url = "https://arrowtv.net/tv/4658/watch?season=1&episode=1",
                    status = EpisodeMatchStatus.UNVERIFIED_TEMPLATE,
                ),
        )

    private fun matchedSevenMovies(): OnlineProviderMatch =
        OnlineProviderMatch(
            providerId = "7movies",
            providerName = "7Movies",
            host = "7movies.mn",
            url = "https://7movies.mn/tv/4658",
            status = ProviderMatchStatus.CONFIRMED,
        )

    private fun matchedReelix(
        tmdbId: Int = 4658,
        episode: OnlineEpisodeRequest = OnlineEpisodeRequest(1, 1),
    ): OnlineProviderMatch =
        OnlineProviderMatch(
            providerId = ProviderNativeAdapterRegistry.PROVIDER_REELIX,
            providerName = "Reelix",
            host = "reelix.ac",
            url = "https://reelix.ac/watch/tv/$tmdbId?season=${episode.season}&episode=${episode.episode}",
            status = ProviderMatchStatus.UNVERIFIED_TEMPLATE,
            episode =
                OnlineEpisodeMatch(
                    request = episode,
                    url = "https://reelix.ac/watch/tv/$tmdbId?season=${episode.season}&episode=${episode.episode}",
                    status = EpisodeMatchStatus.UNVERIFIED_TEMPLATE,
                ),
        )

    private fun routeFetcherResolving(): RecordingRouteFetcher =
        RecordingRouteFetcher { request ->
            val path = request.url.substringBefore('?')
            when {
                path == "https://punkflix.net/tv/4658/1/1.json" -> {
                    EpisodeRouteResponse(200, "application/json;charset=utf-8", routeGrantJson("S01E01", 1452_000).toByteArray())
                }

                path.endsWith("/index.m3u8") -> {
                    EpisodeRouteResponse(200, "application/vnd.apple.mpegurl", routeMasterPlaylist().toByteArray())
                }

                path.endsWith(".m3u8") -> {
                    EpisodeRouteResponse(200, "application/json", routeChildPlaylist(178, 1452.0 / 178).toByteArray())
                }

                else -> {
                    EpisodeRouteResponse(206, "image/jpeg", SEGMENT_PROBE_BYTES)
                }
            }
        }

    private fun routeFetcherMissing(): RecordingRouteFetcher =
        RecordingRouteFetcher { request ->
            if (request.url.substringBefore('?').endsWith(".json")) throw EpisodeRouteNotFoundException()
            error("unexpected " + request.url)
        }

    private fun officialHttpResolving(): RecordingHttpClient =
        RecordingHttpClient { url ->
            when {
                url.startsWith("https://www.youtube.com/results?") -> {
                    OnlineHttpResponse(
                        200,
                        searchPage(
                            searchVideoRenderer(
                                "P1nydF443xM",
                                "Magic Xylophone | S1 E1 | Full Episode | Bluey | Disney Jr.",
                                "Disney Jr. ",
                                "7:28",
                            ),
                        ),
                    )
                }

                url == "https://www.youtube.com/watch?v=P1nydF443xM" -> {
                    OnlineHttpResponse(
                        200,
                        watchPage(
                            watchPlayerResponse(
                                videoId = "P1nydF443xM",
                                title = "Magic Xylophone | S1 E1 | Full Episode | Bluey | Disney Jr.",
                                author = "Disney Jr.",
                                channelId = DISNEY_JR_CHANNEL_ID,
                                lengthSeconds = 448,
                            ),
                        ),
                    )
                }

                else -> {
                    error("unexpected $url")
                }
            }
        }

    private fun officialHttpFailing(): RecordingHttpClient =
        RecordingHttpClient { url ->
            if (url.startsWith("https://www.youtube.com/results?")) throw IOException("timeout")
            error("unexpected $url")
        }

    @Test
    fun `a provider resolution is attributed to ArrowTV and the fallback never runs`() =
        runTest {
            val officialHttp = officialHttpResolving()
            val facade =
                EpisodePlaybackFacade(
                    http = officialHttp,
                    nativeAdapters = ProviderNativeAdapterRegistry.default(routeFetcherResolving()),
                )
            val alf = catalogSeries("tt0090390", "ALF", 4658, 1 to "A.L.F.", 2 to "Strangers in the Night")

            val plan = facade.planEpisodePlayback(alf, OnlineEpisodeRequest(1, 1), listOf(matchedArrowTv(), matchedSevenMovies()))

            assertThat(plan.isPlayable).isTrue()
            assertThat(plan.playable!!.source).isEqualTo(EpisodePlaybackSourceKind.PROVIDER_NATIVE)
            assertThat(plan.playable.playbackKind).isEqualTo(EpisodePlaybackKind.HLS_MASTER)
            assertThat(plan.playable.playbackUrl).startsWith("https://media.punkflix.net/s/")
            assertThat(plan.playable.attribution).isEqualTo("ArrowTV")
            assertThat(plan.playable.attributionId).isEqualTo("arrowtv")
            val arrowTvState = plan.providerNative.adapters.first { it.providerId == "arrowtv" }
            assertThat(arrowTvState.adapterName).isEqualTo("ArrowTvEpisodeAdapter")
            assertThat(arrowTvState.resolution!!.outcome).isEqualTo(ProviderAdapterOutcome.RESOLVED)
            val sevenMoviesState = plan.providerNative.adapters.first { it.providerId == "7movies" }
            assertThat(sevenMoviesState.implemented).isFalse()
            assertThat(sevenMoviesState.resolution).isNull()
            assertThat(plan.officialFallback).isNull()
            assertThat(plan.unresolvedReason).isNull()
            assertThat(officialHttp.requests).isEmpty()
        }

    @Test
    fun `a provider miss falls through to the official fallback with both tiers reported`() =
        runTest {
            val facade =
                EpisodePlaybackFacade(
                    http = officialHttpResolving(),
                    nativeAdapters = ProviderNativeAdapterRegistry.default(routeFetcherMissing()),
                )
            val bluey = catalogSeries("tt7678620", "Bluey", 82728, 1 to "Magic Xylophone", 2 to "Hospital", 3 to "Keepy Uppy")

            val plan = facade.planEpisodePlayback(bluey, OnlineEpisodeRequest(1, 1), listOf(matchedArrowTv()))

            assertThat(plan.isPlayable).isTrue()
            assertThat(plan.playable!!.source).isEqualTo(EpisodePlaybackSourceKind.OFFICIAL_FALLBACK)
            assertThat(plan.playable.playbackKind).isEqualTo(EpisodePlaybackKind.YOUTUBE_WATCH)
            assertThat(plan.playable.playbackUrl).isEqualTo("https://www.youtube.com/watch?v=P1nydF443xM")
            assertThat(plan.playable.videoId).isEqualTo("P1nydF443xM")
            assertThat(plan.playable.attribution).isEqualTo("Disney Jr.")
            assertThat(
                plan.providerNative.adapters
                    .single()
                    .resolution!!
                    .outcome,
            ).isEqualTo(ProviderAdapterOutcome.MISSING_EPISODE)
            assertThat(plan.officialFallback!!.status).isEqualTo(OfficialEpisodeStatus.RESOLVED)
            assertThat(plan.unresolvedReason).isNull()
        }

    @Test
    fun `an unresolved episode names both tiers and how each one failed`() =
        runTest {
            val facade =
                EpisodePlaybackFacade(
                    http = officialHttpFailing(),
                    nativeAdapters = ProviderNativeAdapterRegistry.default(routeFetcherMissing()),
                )
            val regularShow = catalogSeries("tt1710308", "Regular Show", 31132, 1 to "The Power")

            val plan = facade.planEpisodePlayback(regularShow, OnlineEpisodeRequest(1, 1), listOf(matchedArrowTv()))

            assertThat(plan.isPlayable).isFalse()
            assertThat(plan.playable).isNull()
            assertThat(plan.unresolvedReason).contains("missing episode")
            assertThat(plan.unresolvedReason).contains("official fallback: lookup failed")
            assertThat(
                plan.providerNative.adapters
                    .single()
                    .resolution!!
                    .outcome,
            ).isEqualTo(ProviderAdapterOutcome.MISSING_EPISODE)
            assertThat(plan.officialFallback!!.status).isEqualTo(OfficialEpisodeStatus.ERROR)
        }

    @Test
    fun `a matched provider without an adapter is an implementation gap, reported as such`() =
        runTest {
            val facade = EpisodePlaybackFacade(http = officialHttpFailing(), nativeAdapters = ProviderNativeAdapterRegistry.Empty)
            val alf = catalogSeries("tt0090390", "ALF", 4658, 1 to "A.L.F.")

            val plan =
                facade.planEpisodePlayback(
                    alf,
                    OnlineEpisodeRequest(1, 1),
                    listOf(
                        OnlineProviderMatch(
                            providerId = "kaizoku",
                            providerName = "Kaizoku",
                            host = "kaizoku.site",
                            url = "https://kaizoku.site/show/4658",
                            status = ProviderMatchStatus.CONFIRMED,
                        ),
                    ),
                )

            assertThat(
                plan.providerNative.adapters
                    .single()
                    .implemented,
            ).isFalse()
            assertThat(
                plan.providerNative.adapters
                    .single()
                    .adapterName,
            ).isNull()
            assertThat(plan.unresolvedReason).contains("no implemented adapter")
            assertThat(plan.unresolvedReason).contains("Kaizoku")
        }

    @Test
    fun `a 7movies match alone never resolves through the ArrowTV route`() =
        runTest {
            val routeFetcher = routeFetcherResolving()
            val facade =
                EpisodePlaybackFacade(
                    http = officialHttpFailing(),
                    nativeAdapters = ProviderNativeAdapterRegistry.default(routeFetcher),
                )
            val alf = catalogSeries("tt0090390", "ALF", 4658, 1 to "A.L.F.")

            val plan = facade.planEpisodePlayback(alf, OnlineEpisodeRequest(1, 1), listOf(matchedSevenMovies()))

            assertThat(plan.isPlayable).isFalse()
            assertThat(
                plan.providerNative.adapters
                    .single()
                    .providerId,
            ).isEqualTo("7movies")
            assertThat(
                plan.providerNative.adapters
                    .single()
                    .implemented,
            ).isFalse()
            assertThat(plan.unresolvedReason).contains("no implemented adapter")
            assertThat(plan.unresolvedReason).contains("7Movies")
            assertThat(routeFetcher.requests).isEmpty()
        }

    @Test
    fun `without matched providers the provider tier records that and the fallback still runs`() =
        runTest {
            val facade =
                EpisodePlaybackFacade(
                    http = officialHttpResolving(),
                    nativeAdapters = ProviderNativeAdapterRegistry.default(routeFetcherResolving()),
                )
            val bluey = catalogSeries("tt7678620", "Bluey", 82728, 1 to "Magic Xylophone")

            val plan = facade.planEpisodePlayback(bluey, OnlineEpisodeRequest(1, 1))

            assertThat(plan.providerNative.adapters).isEmpty()
            assertThat(plan.playable!!.source).isEqualTo(EpisodePlaybackSourceKind.OFFICIAL_FALLBACK)
            assertThat(plan.unresolvedReason).isNull()
        }

    @Test
    fun `episode playback requires a series title`() =
        runTest {
            val facade = EpisodePlaybackFacade(http = officialHttpFailing())
            val movie = OnlineTitle(imdbId = "tt1375666", kind = OnlineMediaKind.MOVIE, title = "Inception", tmdbId = 27205)

            var thrown: IllegalArgumentException? = null
            try {
                facade.planEpisodePlayback(movie, OnlineEpisodeRequest(1, 1))
            } catch (error: IllegalArgumentException) {
                thrown = error
            }
            assertThat(thrown).isNotNull()
        }

    @Test
    fun `automatic selection never requests Reelix and still resolves ArrowTV without delay`() =
        runTest {
            val routeFetcher = routeFetcherResolving()
            val officialHttp = officialHttpResolving()
            val facade =
                EpisodePlaybackFacade(
                    http = officialHttp,
                    nativeAdapters = ProviderNativeAdapterRegistry.forEpisodeSelection(routeFetcher),
                )
            val alf = catalogSeries("tt0090390", "ALF", 4658, 1 to "A.L.F.", 2 to "Strangers in the Night")

            val plan =
                facade.planEpisodePlayback(
                    alf,
                    OnlineEpisodeRequest(1, 1),
                    listOf(matchedReelix(), matchedArrowTv(), matchedSevenMovies()),
                )

            assertThat(facade.adaptedProviderIds).containsExactly(ProviderNativeAdapterRegistry.PROVIDER_ARROWTV)
            assertThat(plan.isPlayable).isTrue()
            assertThat(plan.playable!!.source).isEqualTo(EpisodePlaybackSourceKind.PROVIDER_NATIVE)
            assertThat(plan.playable.attributionId).isEqualTo(ProviderNativeAdapterRegistry.PROVIDER_ARROWTV)
            assertThat(plan.officialFallback).isNull()
            assertThat(officialHttp.requests).isEmpty()
            assertThat(routeFetcher.requests).isNotEmpty()
            assertThat(routeFetcher.requests.map { it.url }.none { it.contains("reelix.ac") }).isTrue()
            val reelixState =
                plan.providerNative.adapters
                    .first { it.providerId == ProviderNativeAdapterRegistry.PROVIDER_REELIX }
            assertThat(reelixState.implemented).isFalse()
            assertThat(reelixState.adapterName).isNull()
            assertThat(reelixState.resolution).isNull()
        }

    @Test
    fun `automatic selection makes no Reelix request and reaches the official fallback`() =
        runTest {
            val routeFetcher =
                RecordingRouteFetcher { request ->
                    error("no episode route request expected for Reelix-only match: ${request.url}")
                }
            val officialHttp = officialHttpResolving()
            val facade =
                EpisodePlaybackFacade(
                    http = officialHttp,
                    nativeAdapters = ProviderNativeAdapterRegistry.forEpisodeSelection(routeFetcher),
                )
            val bluey =
                catalogSeries("tt7678620", "Bluey", 82728, 1 to "Magic Xylophone", 2 to "Hospital", 3 to "Keepy Uppy")

            val plan = facade.planEpisodePlayback(bluey, OnlineEpisodeRequest(1, 1), listOf(matchedReelix(82728)))

            assertThat(routeFetcher.requests).isEmpty()
            assertThat(officialHttp.requests).hasSize(2)
            val reelixState = plan.providerNative.adapters.single()
            assertThat(reelixState.implemented).isFalse()
            assertThat(reelixState.resolution).isNull()
            assertThat(plan.isPlayable).isTrue()
            assertThat(plan.playable!!.source).isEqualTo(EpisodePlaybackSourceKind.OFFICIAL_FALLBACK)
            assertThat(plan.playable.attribution).isEqualTo("Disney Jr.")
        }
}
