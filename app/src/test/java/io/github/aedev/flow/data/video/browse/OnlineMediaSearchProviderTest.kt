/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.utils.foldForSearch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

class OnlineMediaSearchProviderTest {
    @Test
    fun `provider discovery confirms identity and keeps unverified pages separate`() =
        runTest {
            val directory =
                OnlineProviderDirectory(
                    listOf(
                        provider("a", "a.test", moviePath = "/movie/{tmdb}"),
                        provider("b", "b.test", moviePath = "/movie/{tmdb}"),
                    ),
                )
            val http =
                RecordingHttpClient { url ->
                    when (url) {
                        "https://v3-cinemeta.strem.io/meta/movie/tt1375666.json" -> {
                            OnlineHttpResponse(200, MOVIE_DETAIL_JSON)
                        }

                        "https://a.test/movie/27205" -> {
                            OnlineHttpResponse(200, """<html><head><title>Watch Inception | A</title></head><body></body></html>""")
                        }

                        "https://b.test/movie/27205" -> {
                            OnlineHttpResponse(200, """<html><head><title>Home | B</title></head><body>Browse movies</body></html>""")
                        }

                        else -> {
                            error("unexpected $url")
                        }
                    }
                }
            val search = OnlineMediaSearch(http, directory)
            val title = OnlineTitle(imdbId = "tt1375666", kind = OnlineMediaKind.MOVIE, title = "Inception")

            val result = search.discoverProviders(title)

            assertThat(result.title.tmdbId).isEqualTo(27205)
            assertThat(result.title.title).isEqualTo("Inception")
            assertThat(result.failures).isEmpty()
            assertThat(result.providers.map { it.providerId }).containsExactly("a", "b").inOrder()
            val confirmed = result.providers.first()
            assertThat(confirmed.status).isEqualTo(ProviderMatchStatus.CONFIRMED)
            assertThat(confirmed.evidence).isEqualTo("Watch Inception | A")
            assertThat(confirmed.httpStatus).isEqualTo(200)
            assertThat(confirmed.playback).isEqualTo(OnlinePlaybackState.NOT_RESOLVED)
            assertThat(confirmed.episode).isNull()
            val unverified = result.providers.last()
            assertThat(unverified.status).isEqualTo(ProviderMatchStatus.UNVERIFIED_TEMPLATE)
            assertThat(unverified.evidence).isEqualTo("Home | B")
            assertThat(unverified.playback).isEqualTo(OnlinePlaybackState.NOT_RESOLVED)
            assertThat(result.confirmedProviders.map { it.providerId }).containsExactly("a")
            assertThat(result.unverifiedProviders.map { it.providerId }).containsExactly("b")
            assertThat(http.requests.count { it.contains("/meta/movie/") }).isEqualTo(1)
        }

    @Test
    fun `provider statuses distinguish not found errors challenges and structured evidence`() =
        runTest {
            val directory =
                OnlineProviderDirectory(
                    listOf(
                        provider("gone", "gone.test", moviePath = "/m/{tmdb}"),
                        provider("server", "server.test", moviePath = "/m/{tmdb}"),
                        provider("net", "net.test", moviePath = "/m/{tmdb}"),
                        provider("challenge", "challenge.test", moviePath = "/m/{tmdb}"),
                        provider("missing", "missing.test", moviePath = "/m/{tmdb}"),
                        provider("ldjson", "ldjson.test", moviePath = "/m/{tmdb}"),
                        provider("og", "og.test", moviePath = "/m/{tmdb}"),
                    ),
                )
            val http =
                RecordingHttpClient { url ->
                    when {
                        url == "https://gone.test/m/27205" -> {
                            OnlineHttpResponse(404, "Not Found")
                        }

                        url == "https://server.test/m/27205" -> {
                            OnlineHttpResponse(503, "down")
                        }

                        url == "https://net.test/m/27205" -> {
                            throw IOException("timeout")
                        }

                        url == "https://challenge.test/m/27205" -> {
                            OnlineHttpResponse(200, """<html><head><title>Just a moment...</title></head></html>""")
                        }

                        url == "https://missing.test/m/27205" -> {
                            OnlineHttpResponse(200, """<html><head><title>Title not found — Missing</title></head></html>""")
                        }

                        url == "https://ldjson.test/m/27205" -> {
                            OnlineHttpResponse(
                                200,
                                """<html><head><title>Movie | LD</title><script type="application/ld+json">{"@context":"https://schema.org","@type":"Movie","name":"Inception"}</script></head></html>""",
                            )
                        }

                        url == "https://og.test/m/27205" -> {
                            OnlineHttpResponse(
                                200,
                                """<html><head><title>Site</title><meta property="og:title" content="Watch Inception (2010)"/></head></html>""",
                            )
                        }

                        else -> {
                            error("unexpected $url")
                        }
                    }
                }
            val search = OnlineMediaSearch(http, directory)
            val title = movieTitle(tmdbId = 27205)

            val result = search.discoverProviders(title)

            val status = result.providers.associate { it.providerId to it.status }
            assertThat(status).containsExactly(
                "gone",
                ProviderMatchStatus.NOT_FOUND,
                "server",
                ProviderMatchStatus.ERROR,
                "net",
                ProviderMatchStatus.ERROR,
                "challenge",
                ProviderMatchStatus.ERROR,
                "missing",
                ProviderMatchStatus.NOT_FOUND,
                "ldjson",
                ProviderMatchStatus.CONFIRMED,
                "og",
                ProviderMatchStatus.CONFIRMED,
            )
            assertThat(result.providers.first { it.providerId == "server" }.detail).contains("503")
            assertThat(result.providers.first { it.providerId == "net" }.detail).isEqualTo("timeout")
            assertThat(result.providers.first { it.providerId == "challenge" }.detail).contains("challenge")
            assertThat(result.providers.first { it.providerId == "ldjson" }.evidence).isEqualTo("Inception")
            assertThat(result.providers.first { it.providerId == "og" }.evidence).isEqualTo("Watch Inception (2010)")
            assertThat(result.providers.all { it.playback == OnlinePlaybackState.NOT_RESOLVED }).isTrue()
        }

    @Test
    fun `series episode probes keep episode evidence separate from title confirmation`() =
        runTest {
            val directory =
                OnlineProviderDirectory(
                    listOf(
                        provider(
                            "full",
                            "full.test",
                            seriesPath = "/tv/{tmdb}",
                            episodePath = "/tv/{tmdb}/{season}/{episode}",
                        ),
                        provider(
                            "shell",
                            "shell.test",
                            seriesPath = "/tv/{tmdb}",
                            episodePath = "/tv/{tmdb}?s={season}&e={episode}",
                        ),
                        provider("noep", "noep.test", seriesPath = "/tv/{tmdb}"),
                        provider(
                            "epgone",
                            "epgone.test",
                            seriesPath = "/tv/{tmdb}",
                            episodePath = "/ep/{tmdb}/{season}/{episode}",
                        ),
                        provider(
                            "compact",
                            "compact.test",
                            seriesPath = "/tv/{tmdb}",
                            episodePath = "/tv/{tmdb}-{season}-{episode}",
                        ),
                    ),
                )
            val http =
                RecordingHttpClient { url ->
                    when (url) {
                        "https://full.test/tv/95396" -> {
                            OnlineHttpResponse(200, page("Severance | Full"))
                        }

                        "https://full.test/tv/95396/1/1" -> {
                            OnlineHttpResponse(200, page("Severance Season 1 Episode 1 · Good News About Hell | Full"))
                        }

                        "https://shell.test/tv/95396" -> {
                            OnlineHttpResponse(200, page("Severance | Shell"))
                        }

                        "https://shell.test/tv/95396?s=1&e=1" -> {
                            OnlineHttpResponse(200, page("Severance | Shell"))
                        }

                        "https://noep.test/tv/95396" -> {
                            OnlineHttpResponse(200, page("Severance | Noep"))
                        }

                        "https://epgone.test/tv/95396" -> {
                            OnlineHttpResponse(200, page("Severance | EpGone"))
                        }

                        "https://epgone.test/ep/95396/1/1" -> {
                            OnlineHttpResponse(404, "Not Found")
                        }

                        "https://compact.test/tv/95396" -> {
                            OnlineHttpResponse(200, page("Severance | Compact"))
                        }

                        "https://compact.test/tv/95396-1-1" -> {
                            OnlineHttpResponse(200, page("Watch Severance S1E1 | Compact"))
                        }

                        else -> {
                            error("unexpected $url")
                        }
                    }
                }
            val search = OnlineMediaSearch(http, directory)
            val request = OnlineEpisodeRequest(season = 1, episode = 1)

            val result = search.discoverProviders(seriesTitle(tmdbId = 95396), request)

            val byId = result.providers.associateBy { it.providerId }
            assertThat(byId.values.all { it.status == ProviderMatchStatus.CONFIRMED }).isTrue()
            assertThat(byId.getValue("full").episode?.status).isEqualTo(EpisodeMatchStatus.CONFIRMED)
            assertThat(byId.getValue("full").episode?.url).isEqualTo("https://full.test/tv/95396/1/1")
            assertThat(byId.getValue("full").episode?.evidence).contains("Season 1 Episode 1")
            assertThat(byId.getValue("shell").episode?.status).isEqualTo(EpisodeMatchStatus.UNVERIFIED_TEMPLATE)
            assertThat(byId.getValue("shell").episode?.detail).contains("season and episode")
            assertThat(byId.getValue("noep").episode?.status).isEqualTo(EpisodeMatchStatus.UNSUPPORTED)
            assertThat(byId.getValue("noep").episode?.url).isNull()
            assertThat(byId.getValue("epgone").episode?.status).isEqualTo(EpisodeMatchStatus.NOT_FOUND)
            assertThat(byId.getValue("epgone").episode?.httpStatus).isEqualTo(404)
            assertThat(byId.getValue("compact").episode?.status).isEqualTo(EpisodeMatchStatus.CONFIRMED)
            assertThat(byId.values.all { it.playback == OnlinePlaybackState.NOT_RESOLVED }).isTrue()
            assertThat(byId.values.all { it.episode?.request == request }).isTrue()
            assertThat(http.requests).doesNotContain("https://noep.test/tv/95396?s=1&e=1")
        }

    @Test
    fun `movie discovery ignores episode requests and template building preserves queries`() =
        runTest {
            val directory =
                OnlineProviderDirectory(
                    listOf(
                        OnlineProviderDefinition(
                            id = "movie",
                            name = "Movie",
                            host = "movie.test",
                            moviePath = "/m/{tmdb}?play=1",
                            seriesPath = "/t/{tmdb}",
                            episodePath = "/t/{tmdb}?s={season}&e={episode}",
                        ),
                    ),
                )
            val http =
                RecordingHttpClient { url ->
                    when (url) {
                        "https://movie.test/m/27205?play=1" -> OnlineHttpResponse(200, page("Inception | Movie"))
                        else -> error("unexpected $url")
                    }
                }
            val search = OnlineMediaSearch(http, directory)

            val result = search.discoverProviders(movieTitle(tmdbId = 27205), OnlineEpisodeRequest(1, 1))

            assertThat(result.providers.single().url).isEqualTo("https://movie.test/m/27205?play=1")
            assertThat(result.providers.single().episode).isNull()
            assertThat(http.requests).containsExactly("https://movie.test/m/27205?play=1")
        }

    @Test
    fun `missing tmdb id and detail failures stop provider probes with failures`() =
        runTest {
            val http =
                RecordingHttpClient { url ->
                    when (url) {
                        "https://v3-cinemeta.strem.io/meta/movie/tt1375666.json" -> {
                            OnlineHttpResponse(503, "down")
                        }

                        "https://v3-cinemeta.strem.io/meta/movie/tt0000001.json" -> {
                            OnlineHttpResponse(200, """{"meta":{"id":"tt0000001","name":"Inception"}}""")
                        }

                        else -> {
                            error("unexpected $url")
                        }
                    }
                }
            val search = OnlineMediaSearch(http, OnlineProviderDirectory(listOf(provider("a", "a.test", moviePath = "/m/{tmdb}"))))

            val failed =
                search.discoverProviders(
                    OnlineTitle(imdbId = "tt1375666", kind = OnlineMediaKind.MOVIE, title = "Inception"),
                )
            assertThat(failed.providers).isEmpty()
            assertThat(failed.failures.single().operation).isEqualTo("detail:movie")
            assertThat(failed.failures.single().message).isEqualTo("HTTP 503")

            val noTmdb =
                search.discoverProviders(
                    OnlineTitle(imdbId = "tt0000001", kind = OnlineMediaKind.MOVIE, title = "Inception"),
                )
            assertThat(noTmdb.providers).isEmpty()
            assertThat(noTmdb.failures.single().operation).isEqualTo("detail:movie")
            assertThat(noTmdb.failures.single().message).contains("TMDB id")

            val noImdb =
                search.discoverProviders(OnlineTitle(imdbId = "", kind = OnlineMediaKind.MOVIE, title = "Inception"))
            assertThat(noImdb.providers).isEmpty()
            assertThat(noImdb.failures.single().message).contains("IMDb id")
            assertThat(http.requests).hasSize(2)
        }

    @Test
    fun `unique provider urls are fetched once and concurrency is bounded`() =
        runTest {
            val directory =
                OnlineProviderDirectory(
                    listOf(
                        provider("dup1", "dup.test", moviePath = "/m/{tmdb}"),
                        provider("dup2", "dup.test", moviePath = "/m/{tmdb}"),
                    ),
                )
            val duplicateHttp = RecordingHttpClient { OnlineHttpResponse(200, page("Inception | Dup")) }
            val duplicateSearch = OnlineMediaSearch(duplicateHttp, directory)

            val duplicateResult = duplicateSearch.discoverProviders(movieTitle(tmdbId = 27205))
            assertThat(duplicateResult.providers).hasSize(2)
            assertThat(duplicateResult.providers.map { it.status }).containsExactly(
                ProviderMatchStatus.CONFIRMED,
                ProviderMatchStatus.CONFIRMED,
            )
            assertThat(duplicateHttp.requests).containsExactly("https://dup.test/m/27205")

            val providers =
                (0 until 6).map { index ->
                    provider("p$index", "p$index.test", moviePath = "/m/{tmdb}")
                }
            val active = AtomicInteger(0)
            val maxActive = AtomicInteger(0)
            val http =
                RecordingHttpClient { _ ->
                    val now = active.incrementAndGet()
                    maxActive.updateAndGet { current -> maxOf(current, now) }
                    try {
                        delay(50)
                        OnlineHttpResponse(200, page("Inception | P"))
                    } finally {
                        active.decrementAndGet()
                    }
                }
            val search = OnlineMediaSearch(http, OnlineProviderDirectory(providers), maxConcurrency = 2)

            val result = search.discoverProviders(movieTitle(tmdbId = 27205))

            assertThat(result.providers).hasSize(6)
            assertThat(result.providers.all { it.status == ProviderMatchStatus.CONFIRMED }).isTrue()
            assertThat(maxActive.get()).isEqualTo(2)
            assertThat(http.requests).hasSize(6)
        }

    @Test
    fun `cancelling discovery cancels in-flight provider requests`() =
        runTest {
            val started = CompletableDeferred<Unit>()
            val cancelled = CompletableDeferred<Unit>()
            val http =
                OnlineHttpClient { url ->
                    if (url.endsWith("/meta/movie/tt1375666.json")) {
                        OnlineHttpResponse(200, MOVIE_DETAIL_JSON)
                    } else {
                        started.complete(Unit)
                        try {
                            awaitCancellation()
                        } finally {
                            cancelled.complete(Unit)
                        }
                    }
                }
            val search =
                OnlineMediaSearch(
                    http,
                    OnlineProviderDirectory(listOf(provider("a", "a.test", moviePath = "/m/{tmdb}"))),
                )
            val title = OnlineTitle(imdbId = "tt1375666", kind = OnlineMediaKind.MOVIE, title = "Inception")

            val job = launch { search.discoverProviders(title) }
            started.await()
            job.cancelAndJoin()

            assertThat(cancelled.isCompleted).isTrue()
        }

    @Test
    fun `provider matching folds case accents and whole title phrases`() {
        assertThat(ProviderText.wordsContain("Watch Amélie (2001) | Site", "Amelie")).isTrue()
        assertThat(ProviderText.wordsContain("Watch The Matrix | Site", "The Matrix")).isTrue()
        assertThat(ProviderText.wordsContain("Watch The Matrix Reloaded | Site", "The Matrix")).isTrue()
        assertThat(ProviderText.wordsContain("Watch Inception Lite | Site", "Inception")).isTrue()
        assertThat(ProviderText.wordsContain("Watch Inception", "Inception Extra")).isFalse()
        assertThat("Amélie".foldForSearch()).isEqualTo("amelie")
    }
}
