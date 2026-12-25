/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test

class OnlineMediaSearchAvailabilityTest {
    @Test
    fun `valid matching title survives unrelated footer and help text`() =
        runTest {
            val http =
                RecordingHttpClient { url ->
                    assertThat(url).isEqualTo("https://7movies.mn/movie/603/watch")
                    OnlineHttpResponse(
                        200,
                        """<html><head><title>Watch The Matrix — 7Movies</title></head><body>""" +
                            """<main><h1>The Matrix</h1><p>Stream The Matrix in HD.</p></main>""" +
                            """<div class="help">Need help? Why is a title unavailable? Read about 404 Not Found pages.</div>""" +
                            """<footer>Help Center · 404 Not Found · Report a missing movie</footer>""" +
                            """</body></html>""",
                    )
                }
            val search = OnlineMediaSearch(http, directoryOf("7movies"))

            val match = search.discoverProviders(matrixTitle()).providers.single()

            assertThat(match.status).isEqualTo(ProviderMatchStatus.CONFIRMED)
            assertThat(match.httpStatus).isEqualTo(200)
            assertThat(match.evidence).isEqualTo("Watch The Matrix — 7Movies")
            assertThat(match.playback).isEqualTo(OnlinePlaybackState.NOT_RESOLVED)
        }

    @Test
    fun `numeric 404 title matches without being mistaken for a missing page`() =
        runTest {
            val http =
                RecordingHttpClient { url ->
                    assertThat(url).isEqualTo("https://7movies.mn/movie/404/watch")
                    OnlineHttpResponse(
                        200,
                        """<html><head><title>Watch 404 — 7Movies</title></head><body>""" +
                            """<h1>404</h1><p>404 is streaming in HD.</p>""" +
                            """<footer>Help Center · 404 Not Found</footer>""" +
                            """</body></html>""",
                    )
                }
            val search = OnlineMediaSearch(http, directoryOf("7movies"))
            val title =
                OnlineTitle(
                    imdbId = "tt0000404",
                    kind = OnlineMediaKind.MOVIE,
                    title = "404",
                    year = 2024,
                    tmdbId = 404,
                )

            val match = search.discoverProviders(title).providers.single()

            assertThat(match.status).isEqualTo(ProviderMatchStatus.CONFIRMED)
            assertThat(match.httpStatus).isEqualTo(200)
            assertThat(match.evidence).isEqualTo("Watch 404 — 7Movies")

            val exact404 =
                OnlineProviderPageClassifier.classifyTitlePage(
                    OnlineHttpResponse(200, """<html><head><title>404</title></head></html>"""),
                    "404",
                )
            assertThat(exact404.status).isEqualTo(PageProbeStatus.CONFIRMED)
            assertThat(exact404.evidence).isEqualTo("404")

            val missing404 =
                OnlineProviderPageClassifier.classifyTitlePage(
                    OnlineHttpResponse(200, """<html><head><title>404</title></head></html>"""),
                    "Inception",
                )
            assertThat(missing404.status).isEqualTo(PageProbeStatus.NOT_FOUND)
        }

    @Test
    fun `episode marker confirms with unrelated help text`() =
        runTest {
            val http =
                RecordingHttpClient { url ->
                    when (url) {
                        "https://7movies.mn/tv/1396" -> {
                            OnlineHttpResponse(
                                200,
                                """<html><head><title>Breaking Bad (2008) — Watch on 7Movies</title></head><body>""" +
                                    """<h1>Breaking Bad</h1><footer>Help Center · 404 Not Found</footer>""" +
                                    """</body></html>""",
                            )
                        }

                        "https://7movies.mn/tv/1396/watch?season=2&episode=3" -> {
                            OnlineHttpResponse(
                                200,
                                """<html><head><title>Breaking Bad S 2 · E 3 — Bit by a Dead Bee</title></head><body>""" +
                                    """<main><h1>Breaking Bad S 2 · E 3</h1></main>""" +
                                    """<footer>Help · 404 Not Found · Missing episode?</footer>""" +
                                    """</body></html>""",
                            )
                        }

                        else -> {
                            error("unexpected $url")
                        }
                    }
                }
            val search = OnlineMediaSearch(http, directoryOf("7movies"))
            val episode = OnlineEpisodeRequest(season = 2, episode = 3)

            val result = search.discoverProviders(breakingBadTitle(), episode)

            val match = result.providers.single()
            assertThat(match.status).isEqualTo(ProviderMatchStatus.CONFIRMED)
            assertThat(match.httpStatus).isEqualTo(200)
            assertThat(match.evidence).isEqualTo("Breaking Bad (2008) — Watch on 7Movies")
            assertThat(match.episode?.status).isEqualTo(EpisodeMatchStatus.CONFIRMED)
            assertThat(match.episode?.httpStatus).isEqualTo(200)
            assertThat(match.episode?.evidence).isEqualTo("Breaking Bad S 2 · E 3 — Bit by a Dead Bee")
            assertThat(match.playback).isEqualTo(OnlinePlaybackState.NOT_RESOLVED)
        }

    @Test
    fun `http 404 and 410 remain not found`() =
        runTest {
            val directory =
                OnlineProviderDirectory(
                    listOf(
                        provider("gone404", "gone404.test", moviePath = "/m/{tmdb}"),
                        provider("gone410", "gone410.test", moviePath = "/m/{tmdb}"),
                    ),
                )
            val http =
                RecordingHttpClient { url ->
                    when (url) {
                        "https://gone404.test/m/603" -> OnlineHttpResponse(404, "Not Found")
                        "https://gone410.test/m/603" -> OnlineHttpResponse(410, "Gone")
                        else -> error("unexpected $url")
                    }
                }
            val search = OnlineMediaSearch(http, directory)

            val result = search.discoverProviders(matrixTitle())

            val byId = result.providers.associateBy { it.providerId }
            assertThat(byId.getValue("gone404").status).isEqualTo(ProviderMatchStatus.NOT_FOUND)
            assertThat(byId.getValue("gone404").httpStatus).isEqualTo(404)
            assertThat(byId.getValue("gone404").detail).isEqualTo("HTTP 404")
            assertThat(byId.getValue("gone410").status).isEqualTo(ProviderMatchStatus.NOT_FOUND)
            assertThat(byId.getValue("gone410").httpStatus).isEqualTo(410)
            assertThat(byId.getValue("gone410").detail).isEqualTo("HTTP 410")
            assertThat(result.confirmedProviders).isEmpty()
        }

    @Test
    fun `genuine 200 title and page errors remain not found`() {
        val observedUnavailable =
            """<html><head><title>7Movies — Watch Movies & TV Shows Online in HD</title></head>""" +
                """<body><main><p>This title isn’t available.</p></main></body></html>"""
        assertThat(
            OnlineProviderPageClassifier
                .classifyTitlePage(
                    OnlineHttpResponse(200, observedUnavailable),
                    "The Matrix",
                ).status,
        ).isEqualTo(PageProbeStatus.NOT_FOUND)

        val matchingTitleUnavailable =
            """<html><head><title>Watch The Matrix — 7Movies</title></head>""" +
                """<body><p>This title isn&#8217;t available.</p></body></html>"""
        assertThat(
            OnlineProviderPageClassifier
                .classifyTitlePage(
                    OnlineHttpResponse(200, matchingTitleUnavailable),
                    "The Matrix",
                ).status,
        ).isEqualTo(PageProbeStatus.NOT_FOUND)

        assertThat(
            OnlineProviderPageClassifier
                .classifyTitlePage(
                    OnlineHttpResponse(200, page("Title not found — Missing")),
                    "The Matrix",
                ).status,
        ).isEqualTo(PageProbeStatus.NOT_FOUND)

        assertThat(
            OnlineProviderPageClassifier
                .classifyTitlePage(
                    OnlineHttpResponse(200, "<html><head><title>404 Not Found</title></head></html>"),
                    "The Matrix",
                ).status,
        ).isEqualTo(PageProbeStatus.NOT_FOUND)

        assertThat(
            OnlineProviderPageClassifier
                .classifyTitlePage(
                    OnlineHttpResponse(
                        200,
                        """<html><head><title>Site</title></head><body><h1>Page not found</h1></body></html>""",
                    ),
                    "The Matrix",
                ).status,
        ).isEqualTo(PageProbeStatus.NOT_FOUND)
    }

    @Test
    fun `genuine 200 episode errors remain not found`() {
        val episodeUnavailable =
            """<html><head><title>Breaking Bad S 2 · E 3 — Bit by a Dead Bee</title></head>""" +
                """<body><p>This episode isn’t available.</p></body></html>"""
        val unavailable =
            OnlineProviderPageClassifier.classifyEpisodePage(
                OnlineHttpResponse(200, episodeUnavailable),
                "Breaking Bad",
                OnlineEpisodeRequest(season = 2, episode = 3),
            )
        assertThat(unavailable.status).isEqualTo(PageProbeStatus.NOT_FOUND)

        val missing =
            OnlineProviderPageClassifier.classifyEpisodePage(
                OnlineHttpResponse(200, page("Episode not found — 7Movies")),
                "Breaking Bad",
                OnlineEpisodeRequest(season = 2, episode = 3),
            )
        assertThat(missing.status).isEqualTo(PageProbeStatus.NOT_FOUND)

        val httpGone =
            OnlineProviderPageClassifier.classifyEpisodePage(
                OnlineHttpResponse(404, "Not Found"),
                "Breaking Bad",
                OnlineEpisodeRequest(season = 2, episode = 3),
            )
        assertThat(httpGone.status).isEqualTo(PageProbeStatus.NOT_FOUND)
        assertThat(httpGone.detail).isEqualTo("HTTP 404")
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
