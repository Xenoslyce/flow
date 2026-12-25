/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.live

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.video.browse.EpisodeRouteResolver
import io.github.aedev.flow.data.video.browse.ProviderAdapterOutcome
import io.github.aedev.flow.data.video.browse.ProviderNativeResolution
import io.github.aedev.flow.data.video.browse.ResolvedProviderEpisode
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.VideoRecipeFailure
import io.github.aedev.flow.data.video.browse.VideoRecipeInput
import io.github.aedev.flow.data.video.browse.VideoRecipePlaybackRequest
import io.github.aedev.flow.data.video.browse.VideoRecipeResolution
import io.github.aedev.flow.data.video.browse.VideoRecipeResolver
import kotlinx.coroutines.test.runTest
import org.junit.Test

class LiveEpisodeRouteTest {
    private fun episodeRequest(
        recipeId: String = "b40c00b8",
        titleId: String = "82728",
        episodeId: String = "s1e2",
        episodeName: String? = "Hospital",
        category: VideoBrowseCategory = VideoBrowseCategory.TV_SERIES,
    ): VideoRecipePlaybackRequest =
        VideoRecipePlaybackRequest(
            recipeId = recipeId,
            input = VideoRecipeInput.Episode(category, titleId, episodeId, episodeName),
        )

    @Test
    fun `an episode plan is accepted only in its exact typed shape`() {
        val plan = prepareLiveRecipeStart("b40c00b8", episodeRequest(), recipe = null)
        assertThat(plan).isInstanceOf(LiveRecipeStartPlan.EpisodeRoute::class.java)

        assertThat(prepareLiveRecipeStart("b40c00b8", episodeRequest(titleId = "82728/1"), null))
            .isInstanceOf(LiveRecipeStartPlan.Failed::class.java)
        assertThat(prepareLiveRecipeStart("b40c00b8", episodeRequest(episodeId = "1x02"), null))
            .isInstanceOf(LiveRecipeStartPlan.Failed::class.java)
        assertThat(prepareLiveRecipeStart("b40c00b8", episodeRequest(episodeName = null), null))
            .isInstanceOf(LiveRecipeStartPlan.Failed::class.java)
        assertThat(prepareLiveRecipeStart("b40c00b8", episodeRequest(recipeId = "2beac6d9"), null))
            .isInstanceOf(LiveRecipeStartPlan.Failed::class.java)
        assertThat(
            prepareLiveRecipeStart(
                "b40c00b8",
                VideoRecipePlaybackRequest(
                    recipeId = "b40c00b8",
                    input = VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, "82728"),
                ),
                null,
            ),
        ).isInstanceOf(LiveRecipeStartPlan.Failed::class.java)
    }

    @Test
    fun `the episode route shows its carried identity before the live resolution`() {
        val info = initialEpisodeRouteRecipeInfo(episodeRequest())
        assertThat(info).isNotNull()
        assertThat(info!!.title).isEqualTo("Hospital")
        assertThat(info.channelName).isEqualTo("ArrowTV")
        assertThat(info.isLive).isFalse()

        val fallbackTitle = initialEpisodeRouteRecipeInfo(episodeRequest(episodeName = null))
        assertThat(fallbackTitle!!.title).isEqualTo("s1e2")
    }

    @Test
    fun `a resolved episode route plays through the strict recipe path with attribution`() =
        runTest {
            val played = ArrayList<Triple<String, String, String>>()
            val loads = ArrayList<LiveLoad>()
            val recipes = ArrayList<LiveRecipeInfo>()
            val loader =
                LiveRecipeLoader(
                    recipeResolver = VideoRecipeResolver { _, _ -> VideoRecipeResolution.Failed(VideoRecipeFailure.UNKNOWN_RECIPE) },
                    catalogDiscovery = null,
                    nativeDiscovery = null,
                    episodeRouteResolver =
                        EpisodeRouteResolver { request ->
                            ProviderNativeResolution.Resolved(
                                ResolvedProviderEpisode(
                                    providerId = "arrowtv",
                                    playbackUrl = "https://media.punkflix.net/s/fixture/index.m3u8?t=1700000000",
                                    episodeTitle = "Hospital",
                                    durationSeconds = 438,
                                    identityEvidence = "grant title 'Hospital' matches catalog episode name",
                                    expiresInSec = 14400,
                                ),
                            )
                        },
                    currentRevision = { 0 },
                    publishLoad = { loads += it },
                    publishRecipe = { recipes += it },
                    playRecipe = { recipeId, url, mime -> played += Triple(recipeId, url, mime) },
                )

            loader.startEpisodeRouteRecipe(episodeRequest(), revision = 0)

            assertThat(played).hasSize(1)
            assertThat(played.single().first).isEqualTo("b40c00b8")
            assertThat(played.single().second).startsWith("https://media.punkflix.net/s/")
            assertThat(played.single().third).isEqualTo("application/vnd.apple.mpegurl")
            assertThat(recipes.single().channelName).isEqualTo("ArrowTV")
            assertThat(recipes.single().title).isEqualTo("Hospital")
            assertThat(loads.filterIsInstance<LiveLoad.ReadyRecipe>()).hasSize(1)
        }

    @Test
    fun `episode route outcomes map to honest failures`() =
        runTest {
            fun loaderWith(resolution: ProviderNativeResolution): Pair<LiveRecipeLoader, List<LiveLoad>> {
                val loads = ArrayList<LiveLoad>()
                val loader =
                    LiveRecipeLoader(
                        recipeResolver = VideoRecipeResolver { _, _ -> VideoRecipeResolution.Failed(VideoRecipeFailure.UNKNOWN_RECIPE) },
                        catalogDiscovery = null,
                        nativeDiscovery = null,
                        episodeRouteResolver = EpisodeRouteResolver { resolution },
                        currentRevision = { 0 },
                        publishLoad = { loads += it },
                        publishRecipe = {},
                        playRecipe = { _, _, _ -> },
                    )
                return loader to loads
            }

            val missing = loaderWith(ProviderNativeResolution.Missing("provider answered 404"))
            missing.first.startEpisodeRouteRecipe(episodeRequest(), 0)
            assertThat(
                missing.second
                    .filterIsInstance<LiveLoad.Failed>()
                    .single()
                    .reason,
            ).isEqualTo(LiveFailure.NOT_FOUND)

            val rejected = loaderWith(ProviderNativeResolution.Rejected("grant title names a different episode"))
            rejected.first.startEpisodeRouteRecipe(episodeRequest(), 0)
            assertThat(
                rejected.second
                    .filterIsInstance<LiveLoad.Failed>()
                    .single()
                    .reason,
            ).isEqualTo(LiveFailure.INVALID_RESPONSE)

            val failed = loaderWith(ProviderNativeResolution.Failed("route refused the documented referer contract"))
            failed.first.startEpisodeRouteRecipe(episodeRequest(), 0)
            assertThat(
                failed.second
                    .filterIsInstance<LiveLoad.Failed>()
                    .single()
                    .reason,
            ).isEqualTo(LiveFailure.NETWORK)

            val unavailableLoads = ArrayList<LiveLoad>()
            val unavailable =
                LiveRecipeLoader(
                    recipeResolver = VideoRecipeResolver { _, _ -> VideoRecipeResolution.Failed(VideoRecipeFailure.UNKNOWN_RECIPE) },
                    catalogDiscovery = null,
                    nativeDiscovery = null,
                    episodeRouteResolver = null,
                    currentRevision = { 0 },
                    publishLoad = { load -> unavailableLoads += load },
                    publishRecipe = {},
                    playRecipe = { _, _, _ -> },
                )
            unavailable.startEpisodeRouteRecipe(episodeRequest(), 0)
            assertThat(unavailableLoads.filterIsInstance<LiveLoad.Failed>().single().reason).isEqualTo(LiveFailure.UNAVAILABLE)
        }
}
