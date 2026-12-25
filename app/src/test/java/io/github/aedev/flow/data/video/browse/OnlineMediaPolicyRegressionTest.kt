/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test

class OnlineMediaPolicyRegressionTest {
    @Test
    fun `metadata echo does not confirm an episode when the page reports it missing`() {
        val echoedMissing =
            """<html><head><title>Watch ALF S99E99 online — Kaizoku</title>""" +
                """<meta property="og:title" content="Watch ALF S99E99 online — Kaizoku">""" +
                """<meta name="twitter:title" content="Watch ALF S99E99 online — Kaizoku"></head>""" +
                """<body><main><p>Season 99</p><p>No episodes found</p></main>""" +
                """<script>self.__next_f.push([1, "success:!1,error:\"HTTP 404 Not Found\""])</script></body></html>"""
        val result =
            OnlineProviderPageClassifier.classifyEpisodePage(
                OnlineHttpResponse(200, echoedMissing),
                "ALF",
                OnlineEpisodeRequest(season = 99, episode = 99),
            )
        assertThat(result.status).isEqualTo(PageProbeStatus.NOT_FOUND)

        val staticListingWithoutEmbeddedError =
            """<html><head><title>Watch ALF S1E1 online — Kaizoku</title></head>""" +
                """<body><main><p>Season 1</p><p>No episodes found</p></main></body></html>"""
        val validRoute =
            OnlineProviderPageClassifier.classifyEpisodePage(
                OnlineHttpResponse(200, staticListingWithoutEmbeddedError),
                "ALF",
                OnlineEpisodeRequest(season = 1, episode = 1),
            )
        assertThat(validRoute.status).isEqualTo(PageProbeStatus.CONFIRMED)

        val pageMissingEvenWhenTitleMatches =
            """<html><head><title>Breaking Bad S1E2</title></head>""" +
                """<body><main><h1>Breaking Bad S1E2</h1><p>Page not found</p></main></body></html>"""
        val pageMissing =
            OnlineProviderPageClassifier.classifyEpisodePage(
                OnlineHttpResponse(200, pageMissingEvenWhenTitleMatches),
                "Breaking Bad",
                OnlineEpisodeRequest(season = 1, episode = 2),
            )
        assertThat(pageMissing.status).isEqualTo(PageProbeStatus.NOT_FOUND)
    }

    @Test
    fun `valid title only and structured episode pages stay confirmed`() {
        val titleOnly =
            OnlineProviderPageClassifier.classifyEpisodePage(
                OnlineHttpResponse(200, page("Breaking Bad Season 2 Episode 3 — Bit by a Dead Bee")),
                "Breaking Bad",
                OnlineEpisodeRequest(season = 2, episode = 3),
            )
        assertThat(titleOnly.status).isEqualTo(PageProbeStatus.CONFIRMED)

        val cnoS1E1 = cnoEpisodeHtml(season = 1, episode = 1, name = "A.L.F.")
        val confirmed =
            OnlineProviderPageClassifier.classifyEpisodePage(
                OnlineHttpResponse(200, cnoS1E1),
                "ALF",
                OnlineEpisodeRequest(season = 1, episode = 1),
            )
        assertThat(confirmed.status).isEqualTo(PageProbeStatus.CONFIRMED)
        assertThat(confirmed.evidence).contains("ALF Season 1 Episode 1")

        val wrongRequest =
            OnlineProviderPageClassifier.classifyEpisodePage(
                OnlineHttpResponse(200, cnoS1E1),
                "ALF",
                OnlineEpisodeRequest(season = 1, episode = 2),
            )
        assertThat(wrongRequest.status).isEqualTo(PageProbeStatus.NOT_FOUND)
    }

    @Test
    fun `reelix selected attributes distinguish valid episodes from S1E1 fallback`() {
        val s1e1 = reelixEpisodeHtml(season = 1, episode = 1, title = "A.L.F.")
        assertThat(classifyEpisode(s1e1, 1, 1).status).isEqualTo(PageProbeStatus.CONFIRMED)
        val fallback =
            classifyEpisode(
                reelixEpisodeHtml(season = 1, episode = 1, title = "A.L.F."),
                99,
                99,
            )
        assertThat(fallback.status).isEqualTo(PageProbeStatus.NOT_FOUND)
        assertThat(fallback.detail).contains("different season or episode")

        val selectedMismatch = classifyEpisode(s1e1, 1, 2)
        assertThat(selectedMismatch.status).isEqualTo(PageProbeStatus.NOT_FOUND)

        val s1e2 = reelixEpisodeHtml(season = 1, episode = 2, title = "Strangers in the Night")
        assertThat(classifyEpisode(s1e2, 1, 2).status).isEqualTo(PageProbeStatus.CONFIRMED)

        val genericTitle =
            """<html><head><title>Watch ALF | Reelix</title></head><body>""" +
                """<h1>ALF</h1><div data-watch-page data-type="tv" data-season="2" data-episode="4"></div>""" +
                """</body></html>"""
        assertThat(classifyEpisode(genericTitle, 2, 4).status).isEqualTo(PageProbeStatus.CONFIRMED)
    }

    @Test
    fun `7movies selected option and card confirm real episodes and reject empty search`() {
        val s1e1 = sevenMoviesEpisodeHtml(season = 1, episode = 1, episodeTitle = "A.L.F.")
        val confirmed = classifyEpisode(s1e1, 1, 1)
        assertThat(confirmed.status).isEqualTo(PageProbeStatus.CONFIRMED)
        assertThat(confirmed.evidence).contains("S1 E1")
        assertThat(classifyEpisode(s1e1, 1, 2).status).isEqualTo(PageProbeStatus.NOT_FOUND)

        val empty =
            """<html><head><title>Watch ALF — 7Movies</title>""" +
                """<meta property="og:title" content="7Movies — Watch Movies & TV Shows Online in HD"></head>""" +
                """<body><div class="wp-head-copy"><h1>ALF</h1><p class="wp-ep"><b>S99 · E99</b></p></div>""" +
                """<div class="unified-episodes"><p class="unified-episodes-empty">No episodes match that search.</p>""" +
                """</div></body></html>"""
        val missing = classifyEpisode(empty, 99, 99)
        assertThat(missing.status).isEqualTo(PageProbeStatus.NOT_FOUND)
    }

    @Test
    fun `movie and series metadata detail kinds cannot be relabelled`() =
        runTest {
            val http =
                RecordingHttpClient { url ->
                    when (url) {
                        "https://v3-cinemeta.strem.io/meta/series/tt0090390.json" -> {
                            OnlineHttpResponse(
                                200,
                                """{"meta":{"id":"tt0090390","type":"movie","moviedb_id":603,"name":"ALF"}}""",
                            )
                        }

                        "https://v3-cinemeta.strem.io/meta/movie/tt1375666.json" -> {
                            OnlineHttpResponse(
                                200,
                                """{"meta":{"id":"tt1375666","type":"series","moviedb_id":1396,"name":"Inception"}}""",
                            )
                        }

                        else -> {
                            error("unexpected provider probe $url")
                        }
                    }
                }
            val search =
                OnlineMediaSearch(
                    http,
                    OnlineProviderDirectory(
                        listOf(
                            provider(
                                "tv",
                                "tv.test",
                                seriesPath = "/tv/{tmdb}",
                                episodePath = "/tv/{tmdb}/{season}/{episode}",
                            ),
                            provider("movie", "movie.test", moviePath = "/movie/{tmdb}"),
                        ),
                    ),
                )
            val series =
                OnlineTitle(
                    imdbId = "tt0090390",
                    kind = OnlineMediaKind.SERIES,
                    title = "ALF",
                )
            val movie =
                OnlineTitle(
                    imdbId = "tt1375666",
                    kind = OnlineMediaKind.MOVIE,
                    title = "Inception",
                )

            val seriesResult = search.discoverProviders(series, OnlineEpisodeRequest(1, 1))
            val movieResult = search.discoverProviders(movie)

            assertThat(seriesResult.providers).isEmpty()
            assertThat(seriesResult.failures).hasSize(1)
            assertThat(seriesResult.failures.single().operation).isEqualTo("detail:series")
            assertThat(movieResult.providers).isEmpty()
            assertThat(movieResult.failures).hasSize(1)
            assertThat(movieResult.failures.single().operation).isEqualTo("detail:movie")
            assertThat(http.requests).hasSize(2)
        }

    @Test
    fun `provider pages declaring the wrong content kind are not confirmed`() =
        runTest {
            val http =
                RecordingHttpClient { url ->
                    when (url) {
                        "https://v3-cinemeta.strem.io/meta/series/tt0090390.json" -> {
                            OnlineHttpResponse(
                                200,
                                """{"meta":{"id":"tt0090390","type":"series","moviedb_id":4658,"name":"ALF"}}""",
                            )
                        }

                        "https://kind.test/tv/4658" -> {
                            OnlineHttpResponse(
                                200,
                                """<html><head><title>ALF</title>""" +
                                    """<script type="application/ld+json">""" +
                                    """{"@context":"https://schema.org","@type":"Movie","name":"ALF"}""" +
                                    """</script></head></html>""",
                            )
                        }

                        "https://kind.test/tv/4658/1/1" -> {
                            OnlineHttpResponse(
                                200,
                                """<html><head><title>ALF S1E1</title></head><body>""" +
                                    """<h1>ALF S1E1</h1>""" +
                                    """<script type="application/ld+json">""" +
                                    """{"@context":"https://schema.org","@type":"Movie","name":"ALF"}""" +
                                    """</script></body></html>""",
                            )
                        }

                        else -> {
                            error("unexpected $url")
                        }
                    }
                }
            val search =
                OnlineMediaSearch(
                    http,
                    OnlineProviderDirectory(
                        listOf(
                            provider(
                                "kind",
                                "kind.test",
                                seriesPath = "/tv/{tmdb}",
                                episodePath = "/tv/{tmdb}/{season}/{episode}",
                            ),
                        ),
                    ),
                )
            val result =
                search.discoverProviders(
                    OnlineTitle(
                        imdbId = "tt0090390",
                        kind = OnlineMediaKind.SERIES,
                        title = "ALF",
                    ),
                    OnlineEpisodeRequest(1, 1),
                )

            val match = result.providers.single()
            assertThat(match.status).isEqualTo(ProviderMatchStatus.UNVERIFIED_TEMPLATE)
            assertThat(match.detail).contains("different content kind")
            assertThat(match.episode?.status).isEqualTo(EpisodeMatchStatus.UNVERIFIED_TEMPLATE)
        }

    private fun classifyEpisode(
        html: String,
        season: Int,
        episode: Int,
    ): PageProbeResult =
        OnlineProviderPageClassifier.classifyEpisodePage(
            OnlineHttpResponse(200, html),
            "ALF",
            OnlineEpisodeRequest(season = season, episode = episode),
        )

    private fun cnoEpisodeHtml(
        season: Int,
        episode: Int,
        name: String,
    ): String =
        """<html><head><title>ALF Season $season Episode $episode · $name · Watch Online · Cno.to</title>""" +
            """<meta property="og:title" content="ALF Season $season Episode $episode · $name · Cno.to"></head>""" +
            """<body><main><h1>ALF Season $season Episode $episode: $name</h1></main>""" +
            """<script type="application/ld+json">""" +
            """{"@context":"https://schema.org","@type":"TVEpisode","name":"$name",""" +
            """"episodeNumber":$episode,"partOfSeason":{"@type":"TVSeason","seasonNumber":$season},""" +
            """"partOfSeries":{"@type":"TVSeries","name":"ALF"}}""" +
            """</script></body></html>"""

    private fun reelixEpisodeHtml(
        season: Int,
        episode: Int,
        title: String,
    ): String =
        """<html><head><title>Watch ALF S$season E$episode | Reelix</title>""" +
            """<meta property="og:title" content="Watch ALF S$season E$episode | Reelix"></head>""" +
            """<body><main><h1>ALF</h1></main>""" +
            """<div data-watch-page data-type="tv" data-season="$season" data-episode="$episode" """ +
            """data-episode-title="$title"></div>""" +
            """<a class="reel-episode-sidebar-item is-active" aria-current="true" """ +
            """href="/watch/tv/alf?season=$season&amp;episode=$episode">S$season E$episode</a>""" +
            """</body></html>"""

    private fun sevenMoviesEpisodeHtml(
        season: Int,
        episode: Int,
        episodeTitle: String,
    ): String =
        """<html><head><title>Watch ALF — 7Movies</title>""" +
            """<meta property="og:title" content="7Movies — Watch Movies & TV Shows Online in HD"></head>""" +
            """<body><div class="wp-head-copy"><h1>ALF</h1>""" +
            """<p class="wp-ep"><b>S$season · E$episode</b> — $episodeTitle</p></div>""" +
            """<select aria-label="Season"><option value="1" selected="">Season 1</option>""" +
            """<option value="2">Season 2</option></select>""" +
            """<select class="settings-quality-select"><option value="0:0">The whole show</option>""" +
            """<option value="1:1" selected="">S1 E1 · A.L.F.</option>""" +
            """<option value="1:2">S1 E2 · Strangers in the Night</option></select>""" +
            """<article class="unified-episode-card selected" """ +
            """data-navigation-href="/tv/4658/watch?season=$season&amp;episode=$episode"></article>""" +
            """</body></html>"""
}
