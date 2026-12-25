/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test

class EpisodeRoutePlaybackTest {
    private fun blueyTitle() = catalogSeries("tt7678620", "Bluey", 82728, 1 to "Magic Xylophone", 2 to "Hospital")

    @Test
    fun `builds a typed episode request from catalog references only`() {
        val request = arrowTvEpisodePlaybackRequest(blueyTitle(), OnlineEpisodeRequest(1, 2))!!

        assertThat(request.recipeId).isEqualTo("b40c00b8")
        val input = request.input as VideoRecipeInput.Episode
        assertThat(input.category).isEqualTo(VideoBrowseCategory.TV_SERIES)
        assertThat(input.titleId).isEqualTo("82728")
        assertThat(input.episodeId).isEqualTo("s1e2")
        assertThat(input.episodeName).isEqualTo("Hospital")
    }

    @Test
    fun `episode requests are not built without a TMDB id, a series or the episode name`() {
        val noTmdb = blueyTitle().copy(tmdbId = null)
        assertThat(arrowTvEpisodePlaybackRequest(noTmdb, OnlineEpisodeRequest(1, 2))).isNull()
        assertThat(arrowTvEpisodePlaybackRequest(blueyTitle(), OnlineEpisodeRequest(0, 2))).isNull()
        val unnamed = catalogSeries("tt7678620", "Bluey", 82728, 1 to "Magic Xylophone")
        assertThat(arrowTvEpisodePlaybackRequest(unnamed, OnlineEpisodeRequest(1, 2))).isNull()
    }

    @Test
    fun `the route args parse back into the same typed request`() {
        val request = arrowTvEpisodePlaybackRequest(blueyTitle(), OnlineEpisodeRequest(1, 2))!!
        val parsed =
            parseVideoRecipePlaybackRequest(
                recipeId = request.recipeId,
                kind = "episode",
                category = "TV_SERIES",
                targetId = "82728",
                expectedContentId = "s1e2",
                episodeName = "Hospital",
            )
        assertThat(parsed).isEqualTo(request)
    }

    @Test
    fun `episode route args outside the exact shape are refused`() {
        fun parse(
            recipeId: String? = "b40c00b8",
            targetId: String? = "82728",
            expected: String? = "s1e2",
            episodeName: String? = "Hospital",
            category: String? = "TV_SERIES",
        ): VideoRecipePlaybackRequest? =
            parseVideoRecipePlaybackRequest(
                recipeId = recipeId,
                kind = "episode",
                category = category,
                targetId = targetId,
                expectedContentId = expected,
                episodeName = episodeName,
            )

        assertThat(parse(recipeId = "2beac6d9")).isNull()
        assertThat(parse(recipeId = "e0f55a231399")).isNull()
        assertThat(parse(targetId = "82728/1")).isNull()
        assertThat(parse(targetId = "tmdb")).isNull()
        assertThat(parse(expected = "1x02")).isNull()
        assertThat(parse(expected = null)).isNull()
        assertThat(parse(episodeName = null)).isNull()
        assertThat(parse(episodeName = "  ")).isNull()
        assertThat(parse(episodeName = "x".repeat(121))).isNull()
        assertThat(parse(category = "MOVIES")).isNull()
    }

    @Test
    fun `episode positions and names have exact bounds`() {
        assertThat(isArrowTvEpisodePosition("s1e1")).isTrue()
        assertThat(isArrowTvEpisodePosition("s12e100")).isTrue()
        assertThat(isArrowTvEpisodePosition("S1E1")).isFalse()
        assertThat(isArrowTvEpisodePosition("s0e1")).isFalse()
        assertThat(isArrowTvEpisodePosition("s1e0")).isFalse()
        assertThat(isArrowTvEpisodePosition("1x02")).isFalse()
        assertThat(parseArrowTvEpisodePosition("s3e11")).isEqualTo(3 to 11)
        assertThat(isSafeArrowTvTmdbId("82728")).isTrue()
        assertThat(isSafeArrowTvTmdbId("827281")).isTrue()
        assertThat(isSafeArrowTvTmdbId("eighty")).isFalse()
        assertThat(isSafeArrowTvTmdbId("999999999")).isFalse()
        assertThat(isSafeArrowTvEpisodeName("Desmond's Big Day Out")).isTrue()
        assertThat(isSafeArrowTvEpisodeName("line\nbreak")).isFalse()
    }

    @Test
    fun `the resolver rebuilds catalog identity and resolves the route live`() =
        runTest {
            val fetcher =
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
            val resolver = ArrowTvEpisodeRouteResolver(ArrowTvEpisodeAdapter(fetcher))
            val request = arrowTvEpisodePlaybackRequest(blueyTitle(), OnlineEpisodeRequest(1, 2))!!

            val resolution = resolver.resolveEpisodeRoute(request)

            assertThat(resolution.outcome).isEqualTo(ProviderAdapterOutcome.RESOLVED)
            val episode = (resolution as ProviderNativeResolution.Resolved).episode
            assertThat(episode.providerId).isEqualTo("arrowtv")
            assertThat(episode.episodeTitle).isEqualTo("Hospital")
            assertThat(episode.playbackUrl).startsWith("https://media.punkflix.net/s/")
        }

    @Test
    fun `the resolver refuses inputs that are not the episode route shape`() =
        runTest {
            val resolver = ArrowTvEpisodeRouteResolver(ArrowTvEpisodeAdapter(RecordingRouteFetcher { error("unexpected " + it.url) }))

            val notEpisode =
                resolver.resolveEpisodeRoute(
                    VideoRecipePlaybackRequest(
                        recipeId = "b40c00b8",
                        input = VideoRecipeInput.Title(category = VideoBrowseCategory.TV_SERIES, titleId = "82728"),
                    ),
                )
            assertThat(notEpisode.outcome).isEqualTo(ProviderAdapterOutcome.PLAYBACK_FAILED)

            val wrongRecipe =
                resolver.resolveEpisodeRoute(
                    VideoRecipePlaybackRequest(
                        recipeId = "2beac6d9",
                        input =
                            VideoRecipeInput.Episode(
                                category = VideoBrowseCategory.TV_SERIES,
                                titleId = "82728",
                                episodeId = "s1e2",
                                episodeName = "Hospital",
                            ),
                    ),
                )
            assertThat(wrongRecipe.outcome).isEqualTo(ProviderAdapterOutcome.PLAYBACK_FAILED)
        }

    @Test
    fun `a grant that names a different episode than the route request is rejected`() =
        runTest {
            val fetcher =
                RecordingRouteFetcher { request ->
                    val path = request.url.substringBefore('?')
                    when {
                        path == "https://punkflix.net/tv/82728/1/2.json" -> {
                            EpisodeRouteResponse(
                                200,
                                "application/json",
                                routeGrantJson("Keepy Uppy", 438_000, season = 1, episode = 3).toByteArray(),
                            )
                        }

                        else -> {
                            error("unexpected " + request.url)
                        }
                    }
                }
            val resolver = ArrowTvEpisodeRouteResolver(ArrowTvEpisodeAdapter(fetcher))
            val request = arrowTvEpisodePlaybackRequest(blueyTitle(), OnlineEpisodeRequest(1, 2))!!

            val resolution = resolver.resolveEpisodeRoute(request)

            assertThat(resolution.outcome).isEqualTo(ProviderAdapterOutcome.PROVIDER_REJECTED)
            assertThat((resolution as ProviderNativeResolution.Rejected).detail).contains("neither the episode name nor its marker")
        }
}
