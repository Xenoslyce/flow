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

class OnlineMediaSearchAnantPlayTest {
    @Test
    fun `default directory uses verified AnantPlay hosts and rules`() {
        val directory = OnlineProviderDirectory.Default
        val movies = directory.forKind(OnlineMediaKind.MOVIE).associateBy { it.id }
        val series = directory.forKind(OnlineMediaKind.SERIES).associateBy { it.id }
        val movie = matrixTitle()
        val show = breakingBadTitle()
        val episode = OnlineEpisodeRequest(season = 2, episode = 3)

        assertThat(movies.keys).containsAtLeast("7movies", "cinejoy", "shuttletv")
        assertThat(series.keys).containsAtLeast("7movies", "cinejoy", "shuttletv")
        assertThat(movies.getValue("7movies").host).isEqualTo("7movies.mn")
        assertThat(OnlineProviderUrls.pageUrl(movies.getValue("7movies"), OnlineMediaKind.MOVIE, movie))
            .isEqualTo("https://7movies.mn/movie/603/watch")
        assertThat(OnlineProviderUrls.pageUrl(series.getValue("7movies"), OnlineMediaKind.SERIES, show))
            .isEqualTo("https://7movies.mn/tv/1396")
        assertThat(OnlineProviderUrls.episodeUrl(series.getValue("7movies"), show, episode))
            .isEqualTo("https://7movies.mn/tv/1396/watch?season=2&episode=3")

        assertThat(OnlineProviderUrls.pageUrl(movies.getValue("cinejoy"), OnlineMediaKind.MOVIE, movie))
            .isEqualTo("https://cinejoy.pk/watch/movie/603")
        assertThat(OnlineProviderUrls.pageUrl(series.getValue("cinejoy"), OnlineMediaKind.SERIES, show))
            .isEqualTo("https://cinejoy.pk/series/1396")
        assertThat(OnlineProviderUrls.episodeUrl(series.getValue("cinejoy"), show, episode))
            .isEqualTo("https://cinejoy.pk/watch/tv/1396/2/3")

        assertThat(OnlineProviderUrls.pageUrl(movies.getValue("shuttletv"), OnlineMediaKind.MOVIE, movie))
            .isEqualTo("https://shuttletv.pk/watch/603")
        assertThat(OnlineProviderUrls.pageUrl(series.getValue("shuttletv"), OnlineMediaKind.SERIES, show))
            .isEqualTo("https://shuttletv.pk/watch/1396?s=1&e=1")
        assertThat(OnlineProviderUrls.episodeUrl(series.getValue("shuttletv"), show, episode))
            .isEqualTo("https://shuttletv.pk/watch/1396?s=2&e=3")
    }

    @Test
    fun `7movies confirms observed movie series and S 2 E 3 page identity`() =
        runTest {
            val http =
                RecordingHttpClient { url ->
                    when (url) {
                        "https://7movies.mn/movie/603/watch" -> {
                            OnlineHttpResponse(
                                200,
                                """<html><head><title>Watch The Matrix — 7Movies</title></head><body><h1>The Matrix</h1></body></html>""",
                            )
                        }

                        "https://7movies.mn/tv/1396" -> {
                            OnlineHttpResponse(
                                200,
                                """<html><head><title>Breaking Bad (2008) — Watch on 7Movies</title></head>""" +
                                    """<body><h1>Breaking Bad</h1></body></html>""",
                            )
                        }

                        "https://7movies.mn/tv/1396/watch?season=2&episode=3" -> {
                            OnlineHttpResponse(
                                200,
                                """<html><head><title>Breaking Bad S 2 · E 3 — Bit by a Dead Bee</title></head><body></body></html>""",
                            )
                        }

                        else -> {
                            error("unexpected $url")
                        }
                    }
                }
            val search = OnlineMediaSearch(http, directoryOf("7movies"))
            val episode = OnlineEpisodeRequest(season = 2, episode = 3)

            val movie = search.discoverProviders(matrixTitle())
            val show = search.discoverProviders(breakingBadTitle(), episode)

            val movieMatch = movie.providers.single()
            assertThat(movieMatch.status).isEqualTo(ProviderMatchStatus.CONFIRMED)
            assertThat(movieMatch.evidence).isEqualTo("Watch The Matrix — 7Movies")
            assertThat(movieMatch.httpStatus).isEqualTo(200)
            assertThat(movieMatch.playback).isEqualTo(OnlinePlaybackState.NOT_RESOLVED)
            assertThat(movieMatch.episode).isNull()
            assertThat(movie.confirmedProviders).hasSize(1)

            val showMatch = show.providers.single()
            assertThat(showMatch.status).isEqualTo(ProviderMatchStatus.CONFIRMED)
            assertThat(showMatch.evidence).isEqualTo("Breaking Bad (2008) — Watch on 7Movies")
            assertThat(showMatch.episode?.status).isEqualTo(EpisodeMatchStatus.CONFIRMED)
            assertThat(showMatch.episode?.url)
                .isEqualTo("https://7movies.mn/tv/1396/watch?season=2&episode=3")
            assertThat(showMatch.episode?.httpStatus).isEqualTo(200)
            assertThat(showMatch.episode?.evidence).isEqualTo("Breaking Bad S 2 · E 3 — Bit by a Dead Bee")
            assertThat(showMatch.episode?.request).isEqualTo(episode)
            assertThat(showMatch.playback).isEqualTo(OnlinePlaybackState.NOT_RESOLVED)
            assertThat(http.requests).containsAtLeast(
                "https://7movies.mn/movie/603/watch",
                "https://7movies.mn/tv/1396",
                "https://7movies.mn/tv/1396/watch?season=2&episode=3",
            )
        }

    @Test
    fun `7movies rejects observed invalid 200 not found shell`() =
        runTest {
            val http =
                RecordingHttpClient { url ->
                    assertThat(url).isEqualTo("https://7movies.mn/movie/999999999/watch")
                    OnlineHttpResponse(
                        200,
                        """<html><head><title>7Movies — Watch Movies & TV Shows Online in HD</title></head>""" +
                            """<body><main><p>This title isn’t available.</p></main></body></html>""",
                    )
                }
            val search = OnlineMediaSearch(http, directoryOf("7movies"))

            val result = search.discoverProviders(matrixTitle(tmdbId = 999999999))

            val match = result.providers.single()
            assertThat(match.status).isEqualTo(ProviderMatchStatus.NOT_FOUND)
            assertThat(match.httpStatus).isEqualTo(200)
            assertThat(match.evidence).isEqualTo("7Movies — Watch Movies & TV Shows Online in HD")
            assertThat(match.detail).contains("missing")
            assertThat(match.playback).isEqualTo(OnlinePlaybackState.NOT_RESOLVED)
            assertThat(result.confirmedProviders).isEmpty()
        }

    @Test
    fun `unavailable marker rejects a matching title on 200`() =
        runTest {
            val http =
                RecordingHttpClient {
                    OnlineHttpResponse(
                        200,
                        """<html><head><title>Watch The Matrix — 7Movies</title></head>""" +
                            """<body><p>This title isn&#8217;t available.</p></body></html>""",
                    )
                }
            val search = OnlineMediaSearch(http, directoryOf("7movies"))

            val result = search.discoverProviders(matrixTitle())

            assertThat(result.providers.single().status).isEqualTo(ProviderMatchStatus.NOT_FOUND)
            assertThat(result.confirmedProviders).isEmpty()
        }

    @Test
    fun `cinejoy generic 200 shell stays unverified for every observed route`() =
        runTest {
            val shell =
                """<html><head><title>Cinejoy</title>""" +
                    """<meta name="description" content="Stream Thousands of Movies & TV Shows Free on Cinejoy.">""" +
                    """</head><body><div id="app"></div>""" +
                    """<script>window.__shell={"title":"The Matrix","message":"not found"}</script></body></html>"""
            val http = RecordingHttpClient { OnlineHttpResponse(200, shell) }
            val search = OnlineMediaSearch(http, directoryOf("cinejoy"))
            val episode = OnlineEpisodeRequest(season = 2, episode = 3)

            val movie = search.discoverProviders(matrixTitle())
            val show = search.discoverProviders(breakingBadTitle(), episode)
            val invalid = search.discoverProviders(matrixTitle(tmdbId = 999999999))

            assertThat(movie.providers.single().status).isEqualTo(ProviderMatchStatus.UNVERIFIED_TEMPLATE)
            assertThat(movie.providers.single().httpStatus).isEqualTo(200)
            assertThat(movie.providers.single().evidence).isEqualTo("Cinejoy")
            assertThat(movie.providers.single().playback).isEqualTo(OnlinePlaybackState.NOT_RESOLVED)
            assertThat(movie.confirmedProviders).isEmpty()

            val showMatch = show.providers.single()
            assertThat(showMatch.status).isEqualTo(ProviderMatchStatus.UNVERIFIED_TEMPLATE)
            assertThat(showMatch.episode?.status).isEqualTo(EpisodeMatchStatus.UNVERIFIED_TEMPLATE)
            assertThat(showMatch.episode?.httpStatus).isEqualTo(200)
            assertThat(showMatch.playback).isEqualTo(OnlinePlaybackState.NOT_RESOLVED)

            assertThat(invalid.providers.single().status).isEqualTo(ProviderMatchStatus.UNVERIFIED_TEMPLATE)
            assertThat(invalid.confirmedProviders).isEmpty()
            assertThat(http.requests).containsExactly(
                "https://cinejoy.pk/watch/movie/603",
                "https://cinejoy.pk/series/1396",
                "https://cinejoy.pk/watch/tv/1396/2/3",
                "https://cinejoy.pk/watch/movie/999999999",
            )
        }

    @Test
    fun `shuttletv timeout is an error and never guessed availability`() =
        runTest {
            val http =
                RecordingHttpClient { _ ->
                    throw IOException("timeout")
                }
            val search = OnlineMediaSearch(http, directoryOf("shuttletv"))
            val episode = OnlineEpisodeRequest(season = 2, episode = 3)

            val movie = search.discoverProviders(matrixTitle())
            val show = search.discoverProviders(breakingBadTitle(), episode)

            val movieMatch = movie.providers.single()
            assertThat(movieMatch.status).isEqualTo(ProviderMatchStatus.ERROR)
            assertThat(movieMatch.detail).isEqualTo("timeout")
            assertThat(movieMatch.httpStatus).isNull()
            assertThat(movieMatch.playback).isEqualTo(OnlinePlaybackState.NOT_RESOLVED)
            assertThat(movie.confirmedProviders).isEmpty()

            val showMatch = show.providers.single()
            assertThat(showMatch.status).isEqualTo(ProviderMatchStatus.ERROR)
            assertThat(showMatch.detail).isEqualTo("timeout")
            assertThat(showMatch.episode?.status).isEqualTo(EpisodeMatchStatus.ERROR)
            assertThat(showMatch.episode?.detail).isEqualTo("timeout")
            assertThat(showMatch.episode?.url).isEqualTo("https://shuttletv.pk/watch/1396?s=2&e=3")
            assertThat(showMatch.playback).isEqualTo(OnlinePlaybackState.NOT_RESOLVED)
            assertThat(http.requests).containsExactly(
                "https://shuttletv.pk/watch/603",
                "https://shuttletv.pk/watch/1396?s=1&e=1",
                "https://shuttletv.pk/watch/1396?s=2&e=3",
            )
        }

    @Test
    fun `7movies wrong episode marker does not confirm the requested episode`() =
        runTest {
            val http =
                RecordingHttpClient { url ->
                    when (url) {
                        "https://7movies.mn/tv/1396" -> {
                            OnlineHttpResponse(
                                200,
                                """<html><head><title>Breaking Bad (2008) — Watch on 7Movies</title></head></html>""",
                            )
                        }

                        "https://7movies.mn/tv/1396/watch?season=2&episode=3" -> {
                            OnlineHttpResponse(
                                200,
                                """<html><head><title>Breaking Bad S 2 · E 4 — Bit by a Dead Bee</title></head></html>""",
                            )
                        }

                        else -> {
                            error("unexpected $url")
                        }
                    }
                }
            val search = OnlineMediaSearch(http, directoryOf("7movies"))

            val result = search.discoverProviders(breakingBadTitle(), OnlineEpisodeRequest(season = 2, episode = 3))

            val match = result.providers.single()
            assertThat(match.status).isEqualTo(ProviderMatchStatus.CONFIRMED)
            assertThat(match.episode?.status).isEqualTo(EpisodeMatchStatus.UNVERIFIED_TEMPLATE)
            assertThat(match.episode?.detail).contains("season and episode")
            assertThat(match.episode?.evidence).contains("S 2 · E 4")
            assertThat(match.playback).isEqualTo(OnlinePlaybackState.NOT_RESOLVED)
        }

    @Test
    fun `episode marker for another series does not confirm the episode`() =
        runTest {
            val http =
                RecordingHttpClient { url ->
                    when (url) {
                        "https://7movies.mn/tv/1396" -> {
                            OnlineHttpResponse(
                                200,
                                """<html><head><title>Breaking Bad (2008) — Watch on 7Movies</title></head></html>""",
                            )
                        }

                        "https://7movies.mn/tv/1396/watch?season=2&episode=3" -> {
                            OnlineHttpResponse(
                                200,
                                """<html><head><title>Severance S 2 · E 3 — Good News About Hell</title></head></html>""",
                            )
                        }

                        else -> {
                            error("unexpected $url")
                        }
                    }
                }
            val search = OnlineMediaSearch(http, directoryOf("7movies"))

            val result = search.discoverProviders(breakingBadTitle(), OnlineEpisodeRequest(season = 2, episode = 3))

            val episode = result.providers.single().episode
            assertThat(episode?.status).isEqualTo(EpisodeMatchStatus.UNVERIFIED_TEMPLATE)
            assertThat(episode?.detail).contains("series title was not confirmed")
        }

    private fun directoryOf(vararg ids: String): OnlineProviderDirectory =
        OnlineProviderDirectory(OnlineProviderDirectory.Default.definitions.filter { it.id in ids })

    private fun matrixTitle(tmdbId: Int? = 603): OnlineTitle =
        OnlineTitle(
            imdbId = "tt0133093",
            kind = OnlineMediaKind.MOVIE,
            title = "The Matrix",
            year = 1999,
            tmdbId = tmdbId,
        )

    private fun breakingBadTitle(tmdbId: Int? = 1396): OnlineTitle =
        OnlineTitle(
            imdbId = "tt0903747",
            kind = OnlineMediaKind.SERIES,
            title = "Breaking Bad",
            year = 2008,
            tmdbId = tmdbId,
        )
}
