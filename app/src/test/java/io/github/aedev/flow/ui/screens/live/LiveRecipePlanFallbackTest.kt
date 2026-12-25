/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.live

import androidx.media3.common.MimeTypes
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.video.browse.AnantPlayRecipeCatalog
import io.github.aedev.flow.data.video.browse.ArrowTvEpisodeRoute
import io.github.aedev.flow.data.video.browse.DVIDS_ID
import io.github.aedev.flow.data.video.browse.DVIDS_PAGE_HTML
import io.github.aedev.flow.data.video.browse.DVIDS_PAGE_URL
import io.github.aedev.flow.data.video.browse.DVIDS_RSS_URL
import io.github.aedev.flow.data.video.browse.DVIDS_RSS_XML
import io.github.aedev.flow.data.video.browse.EpisodeRouteResolver
import io.github.aedev.flow.data.video.browse.NATIVE_FIXED_NOW
import io.github.aedev.flow.data.video.browse.NativeFakeFetcher
import io.github.aedev.flow.data.video.browse.NativeProviderCatalogDiscovery
import io.github.aedev.flow.data.video.browse.NativeVideoProvider
import io.github.aedev.flow.data.video.browse.ProviderNativeResolution
import io.github.aedev.flow.data.video.browse.UBU_CATALOG_HTML
import io.github.aedev.flow.data.video.browse.UBU_CATALOG_URL
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.VideoEntryAvailability
import io.github.aedev.flow.data.video.browse.VideoEntryFormat
import io.github.aedev.flow.data.video.browse.VideoRecipeFailure
import io.github.aedev.flow.data.video.browse.VideoRecipeInput
import io.github.aedev.flow.data.video.browse.VideoRecipePlaybackRequest
import io.github.aedev.flow.data.video.browse.VideoRecipeResolution
import io.github.aedev.flow.data.video.browse.VideoRecipeResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.IOException

class LiveRecipePlanFallbackTest {
    private fun info(title: String): LiveRecipeInfo =
        LiveRecipeInfo(
            title = title,
            channelName = "Channel",
            format = VideoEntryFormat.ORIGINAL_VOD,
            availability = VideoEntryAvailability.PLAYABLE,
        )

    private fun versusRequest(): VideoRecipePlaybackRequest =
        VideoRecipePlaybackRequest(
            recipeId = AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA,
            input = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "david"),
        )

    private fun retroRequest(): VideoRecipePlaybackRequest =
        VideoRecipePlaybackRequest(
            recipeId = AnantPlayRecipeCatalog.RECIPE_RETROSTRANGE,
            input = VideoRecipeInput.Live(VideoBrowseCategory.LIVE_TV, "retrostrange-tv"),
        )

    private fun resolved(
        request: VideoRecipePlaybackRequest,
        title: String,
    ): LiveRecipeStartPlan = LiveRecipeStartPlan.Resolved(request, info(title), isDiscovered = false)

    private fun arrowTvRequest(): VideoRecipePlaybackRequest =
        VideoRecipePlaybackRequest(
            recipeId = ArrowTvEpisodeRoute.RECIPE_ID,
            input =
                VideoRecipeInput.Episode(
                    category = VideoBrowseCategory.TV_SERIES,
                    titleId = "82728",
                    episodeId = "s1e2",
                    episodeName = "Hospital",
                ),
            expectedContentId = "s1e2",
        )

    private fun nativeRequest(
        provider: NativeVideoProvider,
        stableId: String,
        expected: String = stableId,
    ): VideoRecipePlaybackRequest =
        VideoRecipePlaybackRequest(
            recipeId = provider.recipeId,
            input = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, stableId),
            expectedContentId = expected,
        )

    private class RecordingLoader(
        resolver: VideoRecipeResolver,
        nativeDiscovery: NativeProviderCatalogDiscovery? = null,
        episodeRouteResolver: EpisodeRouteResolver? = null,
        val revision: () -> Int = { 0 },
        val loads: MutableList<LiveLoad> = ArrayList(),
        val recipes: MutableList<LiveRecipeInfo> = ArrayList(),
        val played: MutableList<Triple<String, String, String>> = ArrayList(),
        play: (String, String, String) -> Unit = { recipeId, url, mime -> played += Triple(recipeId, url, mime) },
    ) {
        val loader =
            LiveRecipeLoader(
                recipeResolver = resolver,
                catalogDiscovery = null,
                nativeDiscovery = nativeDiscovery,
                episodeRouteResolver = episodeRouteResolver,
                currentRevision = revision,
                publishLoad = { loads += it },
                publishRecipe = { recipes += it },
                playRecipe = play,
            )
    }

    @Test
    fun `recoverable primary failure falls through to the playable fallback once`() =
        runTest {
            val primary = versusRequest()
            val fallback = retroRequest()
            val calls = ArrayList<String>()
            val harness =
                RecordingLoader(
                    resolver =
                        VideoRecipeResolver { recipeId, _ ->
                            calls += recipeId
                            if (recipeId == AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA) {
                                VideoRecipeResolution.Failed(VideoRecipeFailure.NOT_FOUND)
                            } else {
                                VideoRecipeResolution.Ready("https://live.retrostrange.com/hls/master.m3u8")
                            }
                        },
                )

            harness.loader.loadRecipePlan(listOf(resolved(primary, "David"), resolved(fallback, "Retro")), 0)

            assertThat(calls)
                .isEqualTo(listOf(AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA, AnantPlayRecipeCatalog.RECIPE_RETROSTRANGE))
            assertThat(harness.played).hasSize(1)
            assertThat(harness.played.single())
                .isEqualTo(Triple(fallback.recipeId, "https://live.retrostrange.com/hls/master.m3u8", MimeTypes.APPLICATION_M3U8))
            assertThat(harness.loads).isEqualTo(listOf(LiveLoad.ReadyRecipe(info("Retro"))))
        }

    @Test
    fun `playable primary stops before any fallback request`() =
        runTest {
            val calls = ArrayList<String>()
            val harness =
                RecordingLoader(
                    resolver =
                        VideoRecipeResolver { recipeId, _ ->
                            calls += recipeId
                            VideoRecipeResolution.Ready("https://vz-6aea00de-b2b.b-cdn.net/master.m3u8")
                        },
                )

            harness.loader.loadRecipePlan(
                listOf(resolved(versusRequest(), "David"), resolved(retroRequest(), "Retro")),
                0,
            )

            assertThat(calls).isEqualTo(listOf(AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA))
            assertThat(harness.played).hasSize(1)
            assertThat(harness.loads).isEqualTo(listOf(LiveLoad.ReadyRecipe(info("David"))))
        }

    @Test
    fun `terminal playback failure does not fall through to another source`() =
        runTest {
            val calls = ArrayList<String>()
            val attempted = ArrayList<String>()
            val harness =
                RecordingLoader(
                    resolver =
                        VideoRecipeResolver { recipeId, _ ->
                            calls += recipeId
                            if (recipeId == AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA) {
                                VideoRecipeResolution.Ready("https://vz-6aea00de-b2b.b-cdn.net/master.m3u8")
                            } else {
                                VideoRecipeResolution.Ready("https://live.retrostrange.com/hls/master.m3u8")
                            }
                        },
                    play = { recipeId, _, _ ->
                        attempted += recipeId
                        throw IllegalStateException("player rejected the stream")
                    },
                )

            harness.loader.loadRecipePlan(
                listOf(resolved(versusRequest(), "David"), resolved(retroRequest(), "Retro")),
                0,
            )

            assertThat(calls).isEqualTo(listOf(AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA))
            assertThat(attempted).isEqualTo(listOf(AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA))
            assertThat(harness.loads).isEqualTo(listOf(LiveLoad.Failed(LiveFailure.PLAYBACK, isRecipe = true)))
        }

    @Test
    fun `non recoverable start failures stop before the fallback`() =
        runTest {
            val calls = ArrayList<String>()
            for (failure in listOf(LiveFailure.RIGHTS_REVIEW_REQUIRED, LiveFailure.OFFLINE)) {
                val harness =
                    RecordingLoader(
                        resolver =
                            VideoRecipeResolver { recipeId, _ ->
                                calls += recipeId
                                VideoRecipeResolution.Ready("https://live.retrostrange.com/hls/master.m3u8")
                            },
                    )
                harness.loader.loadRecipePlan(
                    listOf(LiveRecipeStartPlan.Failed(failure), resolved(retroRequest(), "Retro")),
                    0,
                )
                assertThat(calls).isEmpty()
                assertThat(harness.played).isEmpty()
                assertThat(harness.loads).isEqualTo(listOf(LiveLoad.Failed(failure, isRecipe = true)))
            }
        }

    @Test
    fun `all recoverable failures publish the last honest failure`() =
        runTest {
            val calls = ArrayList<String>()
            val harness =
                RecordingLoader(
                    resolver =
                        VideoRecipeResolver { recipeId, _ ->
                            calls += recipeId
                            if (recipeId == AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA) {
                                VideoRecipeResolution.Failed(VideoRecipeFailure.NOT_FOUND)
                            } else {
                                VideoRecipeResolution.Failed(VideoRecipeFailure.REFUSED)
                            }
                        },
                )

            harness.loader.loadRecipePlan(
                listOf(resolved(versusRequest(), "David"), resolved(retroRequest(), "Retro")),
                0,
            )

            assertThat(calls).hasSize(2)
            assertThat(harness.played).isEmpty()
            assertThat(harness.recipes).isEmpty()
            assertThat(harness.loads).isEqualTo(listOf(LiveLoad.Failed(LiveFailure.REFUSED, isRecipe = true)))
        }

    @Test
    fun `one Play tap never exceeds the verified attempt limit`() =
        runTest {
            val calls = ArrayList<String>()
            val plans = ArrayList<LiveRecipeStartPlan>()
            for (index in 0 until 6) {
                val request =
                    versusRequest().copy(
                        input = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "candidate-$index"),
                        expectedContentId = "candidate-$index",
                    )
                plans += resolved(request, "Candidate $index")
            }
            val harness =
                RecordingLoader(
                    resolver =
                        VideoRecipeResolver { _, input ->
                            val id = (input as VideoRecipeInput.Title).titleId
                            calls += id
                            if (id == "candidate-4") {
                                VideoRecipeResolution.Ready("https://vz-6aea00de-b2b.b-cdn.net/master.m3u8")
                            } else {
                                VideoRecipeResolution.Failed(VideoRecipeFailure.NOT_FOUND)
                            }
                        },
                )

            harness.loader.loadRecipePlan(plans, 0)

            assertThat(calls).isEqualTo(listOf("candidate-0", "candidate-1", "candidate-2", "candidate-3"))
            assertThat(harness.played).isEmpty()
            assertThat(harness.loads).isEqualTo(listOf(LiveLoad.Failed(LiveFailure.NOT_FOUND, isRecipe = true)))
        }

    @Test
    fun `stale revision suppresses late success and later fallbacks`() =
        runTest {
            var revision = 0
            val calls = ArrayList<String>()
            val harness =
                RecordingLoader(
                    resolver =
                        VideoRecipeResolver { recipeId, _ ->
                            calls += recipeId
                            revision = 1
                            VideoRecipeResolution.Ready("https://vz-6aea00de-b2b.b-cdn.net/master.m3u8")
                        },
                    revision = { revision },
                )

            harness.loader.loadRecipePlan(
                listOf(resolved(versusRequest(), "David"), resolved(retroRequest(), "Retro")),
                0,
            )

            assertThat(calls).isEqualTo(listOf(AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA))
            assertThat(harness.played).isEmpty()
            assertThat(harness.recipes).isEmpty()
            assertThat(harness.loads).isEmpty()

            var failureRevision = 0
            val failureCalls = ArrayList<String>()
            val staleFailure =
                RecordingLoader(
                    resolver =
                        VideoRecipeResolver { recipeId, _ ->
                            failureCalls += recipeId
                            failureRevision = 1
                            VideoRecipeResolution.Failed(VideoRecipeFailure.NOT_FOUND)
                        },
                    revision = { failureRevision },
                )
            staleFailure.loader.loadRecipePlan(
                listOf(resolved(versusRequest(), "David"), resolved(retroRequest(), "Retro")),
                0,
            )
            assertThat(failureCalls).isEqualTo(listOf(AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA))
            assertThat(staleFailure.played).isEmpty()
            assertThat(staleFailure.loads).isEmpty()
        }

    @Test
    fun `resolver cancellation propagates without publishing or falling back`() =
        runTest {
            val calls = ArrayList<String>()
            val harness =
                RecordingLoader(
                    resolver =
                        VideoRecipeResolver { recipeId, _ ->
                            calls += recipeId
                            throw CancellationException("left the screen")
                        },
                )
            var cancellation: Throwable? = null
            try {
                harness.loader.loadRecipePlan(
                    listOf(resolved(versusRequest(), "David"), resolved(retroRequest(), "Retro")),
                    0,
                )
            } catch (error: CancellationException) {
                cancellation = error
            }

            assertThat(cancellation).isInstanceOf(CancellationException::class.java)
            assertThat(calls).isEqualTo(listOf(AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA))
            assertThat(harness.played).isEmpty()
            assertThat(harness.loads).isEmpty()
        }

    @Test
    fun `recoverable native failure falls through to the verified native fallback`() =
        runTest {
            val fetcher =
                NativeFakeFetcher { _, url ->
                    when (url) {
                        UBU_CATALOG_URL -> UBU_CATALOG_HTML
                        DVIDS_RSS_URL -> DVIDS_RSS_XML
                        DVIDS_PAGE_URL -> DVIDS_PAGE_HTML
                        else -> throw IOException("missing fixture page")
                    }
                }
            val discovery =
                NativeProviderCatalogDiscovery(fetcher, kotlinx.coroutines.Dispatchers.Unconfined) { NATIVE_FIXED_NOW }
            val ubu = nativeRequest(NativeVideoProvider.UBU, "aalto")
            val dvids = nativeRequest(NativeVideoProvider.DVIDS, DVIDS_ID)
            val harness =
                RecordingLoader(
                    resolver = VideoRecipeResolver { _, _ -> VideoRecipeResolution.Failed(VideoRecipeFailure.UNKNOWN_RECIPE) },
                    nativeDiscovery = discovery,
                )
            val plans =
                listOf(
                    prepareLiveRecipeStart(ubu.recipeId, ubu, recipe = null),
                    prepareLiveRecipeStart(dvids.recipeId, dvids, recipe = null),
                )

            harness.loader.loadRecipePlan(plans, 0)

            assertThat(harness.played).hasSize(1)
            assertThat(harness.played.single().first).isEqualTo(NativeVideoProvider.DVIDS.recipeId)
            assertThat(harness.played.single().second).startsWith("https://www.dvidshub.net/video/$DVIDS_ID")
            assertThat(harness.played.single().third).isEqualTo(MimeTypes.APPLICATION_M3U8)
            assertThat(harness.recipes).hasSize(1)
            assertThat(harness.recipes.single().channelName).isEqualTo("U.S. Army")
            assertThat(harness.loads).hasSize(1)
            assertThat(harness.loads.single()).isInstanceOf(LiveLoad.ReadyRecipe::class.java)
        }

    @Test
    fun `native content id mismatch and unapproved stream url reject without playing`() =
        runTest {
            val mismatchedFetcher =
                NativeFakeFetcher { _, url ->
                    when (url) {
                        UBU_CATALOG_URL -> UBU_CATALOG_HTML
                        else -> throw IOException("missing fixture page")
                    }
                }
            val mismatchedDiscovery =
                NativeProviderCatalogDiscovery(mismatchedFetcher, kotlinx.coroutines.Dispatchers.Unconfined) { NATIVE_FIXED_NOW }
            val mismatchHarness =
                RecordingLoader(
                    resolver = VideoRecipeResolver { _, _ -> VideoRecipeResolution.Failed(VideoRecipeFailure.UNKNOWN_RECIPE) },
                    nativeDiscovery = mismatchedDiscovery,
                )
            val mismatchedRequest = nativeRequest(NativeVideoProvider.UBU, "aalto", expected = "different-id")
            mismatchHarness.loader.loadRecipePlan(
                listOf(prepareLiveRecipeStart(mismatchedRequest.recipeId, mismatchedRequest, recipe = null)),
                0,
            )
            assertThat(mismatchHarness.played).isEmpty()
            assertThat(mismatchHarness.recipes).isEmpty()
            assertThat(mismatchHarness.loads)
                .isEqualTo(listOf(LiveLoad.Failed(LiveFailure.INVALID_RESPONSE, isRecipe = true)))

            val unsafePage =
                "<html><body><video><source src=\"https://evil.example/hls/123456/master.m3u8\"></video></body></html>"
            val unsafeFetcher =
                NativeFakeFetcher { _, url ->
                    when (url) {
                        UBU_CATALOG_URL -> UBU_CATALOG_HTML
                        "https://ubu.com/film/aalto.html" -> unsafePage
                        else -> throw IOException("missing fixture page")
                    }
                }
            val unsafeDiscovery =
                NativeProviderCatalogDiscovery(unsafeFetcher, kotlinx.coroutines.Dispatchers.Unconfined) { NATIVE_FIXED_NOW }
            val unsafeHarness =
                RecordingLoader(
                    resolver = VideoRecipeResolver { _, _ -> VideoRecipeResolution.Failed(VideoRecipeFailure.UNKNOWN_RECIPE) },
                    nativeDiscovery = unsafeDiscovery,
                )
            val ubu = nativeRequest(NativeVideoProvider.UBU, "aalto")
            unsafeHarness.loader.loadRecipePlan(
                listOf(prepareLiveRecipeStart(ubu.recipeId, ubu, recipe = null)),
                0,
            )
            assertThat(unsafeHarness.played).isEmpty()
            assertThat(unsafeHarness.recipes).isEmpty()
            assertThat(unsafeHarness.loads)
                .isEqualTo(listOf(LiveLoad.Failed(LiveFailure.INVALID_RESPONSE, isRecipe = true)))
        }

    @Test
    fun `recoverable episode route failure falls through to the verified fallback`() =
        runTest {
            val episodeCalls = ArrayList<VideoRecipePlaybackRequest>()
            val recipeCalls = ArrayList<String>()
            val fallback = retroRequest()
            val harness =
                RecordingLoader(
                    resolver =
                        VideoRecipeResolver { recipeId, _ ->
                            recipeCalls += recipeId
                            VideoRecipeResolution.Ready("https://live.retrostrange.com/hls/master.m3u8")
                        },
                    episodeRouteResolver =
                        EpisodeRouteResolver { request ->
                            episodeCalls += request
                            ProviderNativeResolution.Missing("episode grant missing")
                        },
                )
            val episodePlan = prepareLiveRecipeStart(ArrowTvEpisodeRoute.RECIPE_ID, arrowTvRequest(), recipe = null)

            harness.loader.loadRecipePlan(listOf(episodePlan, resolved(fallback, "Retro")), 0)

            assertThat(episodeCalls).hasSize(1)
            assertThat(recipeCalls).isEqualTo(listOf(AnantPlayRecipeCatalog.RECIPE_RETROSTRANGE))
            assertThat(harness.played).hasSize(1)
            assertThat(harness.played.single().first).isEqualTo(fallback.recipeId)
            assertThat(harness.loads).isEqualTo(listOf(LiveLoad.ReadyRecipe(info("Retro"))))
        }
}
