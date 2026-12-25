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

class OnlineMediaSearchTest {
    @Test
    fun `title search returns ranked catalog metadata and dedupes ids`() =
        runTest {
            val http =
                RecordingHttpClient { url ->
                    assertThat(url).isEqualTo("https://v3-cinemeta.strem.io/catalog/movie/top/search=Inception.json")
                    OnlineHttpResponse(200, MOVIE_SEARCH_JSON)
                }
            val search = OnlineMediaSearch(http, OnlineProviderDirectory(emptyList()))

            val result = search.searchTitles("  Inception  ", setOf(OnlineMediaKind.MOVIE))

            assertThat(result.isComplete).isTrue()
            assertThat(result.query).isEqualTo("Inception")
            assertThat(result.kinds).containsExactly(OnlineMediaKind.MOVIE)
            assertThat(result.titles.map { it.imdbId }).containsExactly("tt1375666", "tt6793710", "tt5581256").inOrder()
            assertThat(result.titles.first().title).isEqualTo("Inception")
            assertThat(result.titles.first().year).isEqualTo(2010)
            assertThat(result.titles.first().kind).isEqualTo(OnlineMediaKind.MOVIE)
            assertThat(result.titles.first().tmdbId).isNull()
            assertThat(result.titles.first().posterUrl).isEqualTo("https://images.metahub.space/poster/small/tt1375666/img")
            assertThat(result.titles.last().imdbId).isEqualTo("tt5581256")
            assertThat(result.titles.last().year).isEqualTo(2019)
            assertThat(http.requests).hasSize(1)
        }

    @Test
    fun `search returns movie and series candidates with encoded query`() =
        runTest {
            val http =
                RecordingHttpClient { url ->
                    when {
                        url.contains("/movie/") -> {
                            OnlineHttpResponse(
                                200,
                                """{"metas":[{"id":"tt0000001","type":"movie","name":"Spider Man","releaseInfo":"2002"}]}""",
                            )
                        }

                        url.contains("/series/") -> {
                            OnlineHttpResponse(
                                200,
                                """{"metas":[{"id":"tt0000002","type":"series","name":"Spider Man","releaseInfo":"2024–"}]}""",
                            )
                        }

                        else -> {
                            error("unexpected $url")
                        }
                    }
                }
            val search = OnlineMediaSearch(http, OnlineProviderDirectory(emptyList()))

            val result = search.searchTitles("Spider Man")

            assertThat(result.titles.map { it.kind }).containsExactly(OnlineMediaKind.MOVIE, OnlineMediaKind.SERIES).inOrder()
            assertThat(result.titles.map { it.year }).containsExactly(2002, 2024).inOrder()
            assertThat(http.requests)
                .containsExactly(
                    "https://v3-cinemeta.strem.io/catalog/movie/top/search=Spider%20Man.json",
                    "https://v3-cinemeta.strem.io/catalog/series/top/search=Spider%20Man.json",
                )
        }

    @Test
    fun `blank and nonsense queries return no invented titles`() =
        runTest {
            val http = RecordingHttpClient { OnlineHttpResponse(200, """{"metas":[]}""") }
            val search = OnlineMediaSearch(http, OnlineProviderDirectory(emptyList()))

            val blank = search.searchTitles("   ")
            assertThat(blank.titles).isEmpty()
            assertThat(http.requests).isEmpty()

            val nonsense = search.searchTitles("zzzzqqqxxyy123")
            assertThat(nonsense.titles).isEmpty()
            assertThat(nonsense.failures).isEmpty()
            assertThat(http.requests).hasSize(2)
        }

    @Test
    fun `one failed search kind keeps the other kind and reports the failure`() =
        runTest {
            val http =
                RecordingHttpClient { url ->
                    when {
                        url.contains("/movie/") -> OnlineHttpResponse(503, "down")
                        url.contains("/series/") -> OnlineHttpResponse(200, SERIES_SEARCH_JSON)
                        else -> error("unexpected $url")
                    }
                }
            val search = OnlineMediaSearch(http, OnlineProviderDirectory(emptyList()))

            val result = search.searchTitles("Severance")

            assertThat(result.titles.map { it.imdbId }).containsExactly("tt11280740")
            assertThat(result.isComplete).isFalse()
            assertThat(result.failures).hasSize(1)
            assertThat(result.failures.single().operation).isEqualTo("search:movie")
            assertThat(result.failures.single().message).isEqualTo("HTTP 503")
            assertThat(result.failures.single().url).contains("/catalog/movie/")
        }

    @Test
    fun `malformed and failed metadata responses are visible failures`() =
        runTest {
            val http =
                RecordingHttpClient { url ->
                    if (url.contains("/movie/")) throw IOException("offline")
                    OnlineHttpResponse(200, "not json")
                }
            val search = OnlineMediaSearch(http, OnlineProviderDirectory(emptyList()))

            val result = search.searchTitles("Anything")

            assertThat(result.titles).isEmpty()
            assertThat(result.failures.map { it.operation }).containsExactly("search:movie", "search:series").inOrder()
            assertThat(result.failures.first().message).isEqualTo("offline")
            assertThat(result.failures.last().message).isEqualTo("Unreadable metadata response")
        }

    @Test
    fun `search and discover enriches and probes the top title`() =
        runTest {
            val http =
                RecordingHttpClient { url ->
                    when {
                        url.contains("/catalog/movie/") -> {
                            OnlineHttpResponse(200, MOVIE_SEARCH_JSON)
                        }

                        url == "https://v3-cinemeta.strem.io/meta/movie/tt1375666.json" -> {
                            OnlineHttpResponse(200, MOVIE_DETAIL_JSON)
                        }

                        url == "https://a.test/m/27205" -> {
                            OnlineHttpResponse(200, page("Inception | A"))
                        }

                        else -> {
                            error("unexpected $url")
                        }
                    }
                }
            val search =
                OnlineMediaSearch(
                    http,
                    OnlineProviderDirectory(listOf(provider("a", "a.test", moviePath = "/m/{tmdb}"))),
                )

            val page = search.searchAndDiscover("Inception", kinds = setOf(OnlineMediaKind.MOVIE))

            assertThat(page.search.titles).isNotEmpty()
            assertThat(page.discoveries).hasSize(1)
            assertThat(
                page.discoveries
                    .single()
                    .title.tmdbId,
            ).isEqualTo(27205)
            assertThat(page.discoveries.single().confirmedProviders).hasSize(1)
        }
}
