/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test

class EpisodeRouteIdentityTest {
    @Test
    fun `a route request is not built when the catalog has no episode name`() {
        val title =
            OnlineTitle(
                imdbId = "tt7678620",
                kind = OnlineMediaKind.SERIES,
                title = "Bluey",
                tmdbId = 82728,
                episodes = listOf(OnlineEpisode(1, 1, "Magic Xylophone")),
            )

        assertThat(arrowTvEpisodePlaybackRequest(title, OnlineEpisodeRequest(1, 2))).isNull()
    }

    @Test
    fun `the resolver refuses an unnamed episode before touching the route`() =
        runTest {
            val fetcher = RecordingRouteFetcher { error("unexpected " + it.url) }
            val resolver = ArrowTvEpisodeRouteResolver(ArrowTvEpisodeAdapter(fetcher))
            val request =
                VideoRecipePlaybackRequest(
                    recipeId = ArrowTvEpisodeRoute.RECIPE_ID,
                    input =
                        VideoRecipeInput.Episode(
                            category = VideoBrowseCategory.TV_SERIES,
                            titleId = "82728",
                            episodeId = "s1e2",
                            episodeName = null,
                        ),
                    expectedContentId = "s1e2",
                )

            val resolution = resolver.resolveEpisodeRoute(request)

            assertThat(resolution).isInstanceOf(ProviderNativeResolution.Failed::class.java)
            assertThat((resolution as ProviderNativeResolution.Failed).detail).contains("catalog episode name")
            assertThat(fetcher.requests).isEmpty()
        }
}
