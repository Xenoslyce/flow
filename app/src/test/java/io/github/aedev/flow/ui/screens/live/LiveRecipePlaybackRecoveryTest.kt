/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.live

import androidx.media3.common.PlaybackException
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.video.browse.AnantPlayRecipeCatalog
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

class LiveRecipePlaybackRecoveryTest {
    private fun info(title: String): LiveRecipeInfo =
        LiveRecipeInfo(
            title = title,
            channelName = "Channel",
            format = VideoEntryFormat.ORIGINAL_VOD,
            availability = VideoEntryAvailability.PLAYABLE,
        )

    private fun request(
        recipeId: String,
        targetId: String,
        category: VideoBrowseCategory = VideoBrowseCategory.MOVIES,
    ): VideoRecipePlaybackRequest =
        VideoRecipePlaybackRequest(
            recipeId = recipeId,
            input = VideoRecipeInput.Title(category, targetId),
        )

    private fun versusRequest(): VideoRecipePlaybackRequest = request(AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA, "david")

    private fun redBullRequest(): VideoRecipePlaybackRequest =
        request(AnantPlayRecipeCatalog.RECIPE_RED_BULL, "red-bull-bc-one-world-final-2026-toronto")

    private fun ultimediaRequest(): VideoRecipePlaybackRequest = request(AnantPlayRecipeCatalog.RECIPE_ULTIMEDIA, "3m50u3f")

    private fun retroRequest(): VideoRecipePlaybackRequest =
        request(
            AnantPlayRecipeCatalog.RECIPE_RETROSTRANGE,
            "retrostrange-tv",
            VideoBrowseCategory.LIVE_TV,
        )

    private fun resolved(
        request: VideoRecipePlaybackRequest,
        title: String,
    ): LiveRecipeStartPlan = LiveRecipeStartPlan.Resolved(request, info(title), isDiscovered = false)

    private fun approvedUrl(recipeId: String): String =
        when (recipeId) {
            AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA -> "https://vz-6aea00de-b2b.b-cdn.net/master.m3u8"
            AnantPlayRecipeCatalog.RECIPE_RED_BULL -> "https://play.redbull.com/hls/master.m3u8"
            AnantPlayRecipeCatalog.RECIPE_ULTIMEDIA -> "https://assets.digiteka.com/hls/master.m3u8"
            AnantPlayRecipeCatalog.RECIPE_RETROSTRANGE -> "https://live.retrostrange.com/hls/master.m3u8"
            else -> error("unexpected recipe $recipeId")
        }

    private fun fourPlans(): List<LiveRecipeStartPlan> =
        listOf(
            resolved(versusRequest(), "David"),
            resolved(redBullRequest(), "Red Bull"),
            resolved(ultimediaRequest(), "Ultimedia"),
            resolved(retroRequest(), "Retro"),
        )

    private class RecordingHarness(
        resolver: VideoRecipeResolver,
        val events: MutableList<String>,
    ) {
        val loads = ArrayList<LiveLoad>()
        val recipes = ArrayList<LiveRecipeInfo>()
        val played = ArrayList<Triple<String, String, String>>()
        val loader =
            LiveRecipeLoader(
                recipeResolver = resolver,
                catalogDiscovery = null,
                nativeDiscovery = null,
                episodeRouteResolver = null,
                currentRevision = { 0 },
                publishLoad = { loads += it },
                publishRecipe = { recipes += it },
                playRecipe = { recipeId, url, mime ->
                    played += Triple(recipeId, url, mime)
                    events += "play:$recipeId"
                },
            )
    }

    private fun readyResolver(
        events: MutableList<String>,
        overrides: Map<String, VideoRecipeResolution> = emptyMap(),
    ): VideoRecipeResolver =
        VideoRecipeResolver { recipeId, _ ->
            events += "resolve:$recipeId"
            overrides[recipeId] ?: VideoRecipeResolution.Ready(approvedUrl(recipeId))
        }

    @Test
    fun `recoverable playback error advances to the next verified plan once in order`() =
        runTest {
            val events = ArrayList<String>()
            val plans = listOf(resolved(versusRequest(), "David"), resolved(ultimediaRequest(), "Ultimedia"))
            val harness = RecordingHarness(readyResolver(events), events)
            val recovery = LiveRecipePlaybackRecovery()
            recovery.start(plans)

            harness.loader.loadRecipePlan(plans, 0, onPlanReady = recovery::onPlanReady)
            val decision =
                recovery.onPlaybackError(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
            assertThat(decision).isEqualTo(LiveRecipePlaybackDecision.Continue(plans, 1))

            val continued = (decision as LiveRecipePlaybackDecision.Continue)
            harness.loader.loadRecipePlan(
                continued.plans,
                0,
                startIndex = continued.startIndex,
                onPlanReady = recovery::onPlanReady,
            )

            assertThat(events)
                .containsExactly(
                    "resolve:${AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA}",
                    "play:${AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA}",
                    "resolve:${AnantPlayRecipeCatalog.RECIPE_ULTIMEDIA}",
                    "play:${AnantPlayRecipeCatalog.RECIPE_ULTIMEDIA}",
                ).inOrder()
            assertThat(harness.played).hasSize(2)
            assertThat(harness.played.map { it.first })
                .containsExactly(
                    AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA,
                    AnantPlayRecipeCatalog.RECIPE_ULTIMEDIA,
                ).inOrder()
            assertThat(harness.loads)
                .isEqualTo(listOf(LiveLoad.ReadyRecipe(info("David")), LiveLoad.ReadyRecipe(info("Ultimedia"))))
        }

    @Test
    fun `async recovery rejects an unapproved fallback url and uses the next exact plan`() =
        runTest {
            val events = ArrayList<String>()
            val plans =
                listOf(
                    resolved(versusRequest(), "David"),
                    resolved(ultimediaRequest(), "Ultimedia"),
                    resolved(redBullRequest(), "Red Bull"),
                )
            val harness =
                RecordingHarness(
                    readyResolver(
                        events,
                        overrides =
                            mapOf(
                                AnantPlayRecipeCatalog.RECIPE_ULTIMEDIA to
                                    VideoRecipeResolution.Ready("https://evil.example/live.m3u8"),
                            ),
                    ),
                    events,
                )
            val recovery = LiveRecipePlaybackRecovery()
            recovery.start(plans)
            harness.loader.loadRecipePlan(plans, 0, onPlanReady = recovery::onPlanReady)

            val decision =
                recovery.onPlaybackError(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
                    as LiveRecipePlaybackDecision.Continue
            assertThat(decision.startIndex).isEqualTo(1)
            harness.loader.loadRecipePlan(
                decision.plans,
                0,
                startIndex = decision.startIndex,
                onPlanReady = recovery::onPlanReady,
            )

            assertThat(events)
                .containsExactly(
                    "resolve:${AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA}",
                    "play:${AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA}",
                    "resolve:${AnantPlayRecipeCatalog.RECIPE_ULTIMEDIA}",
                    "resolve:${AnantPlayRecipeCatalog.RECIPE_RED_BULL}",
                    "play:${AnantPlayRecipeCatalog.RECIPE_RED_BULL}",
                ).inOrder()
            assertThat(harness.played.map { it.first })
                .containsExactly(
                    AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA,
                    AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                ).inOrder()
            assertThat(harness.played.map { it.second })
                .containsExactly(
                    "https://vz-6aea00de-b2b.b-cdn.net/master.m3u8",
                    "https://play.redbull.com/hls/master.m3u8",
                ).inOrder()
            assertThat(harness.loads)
                .isEqualTo(listOf(LiveLoad.ReadyRecipe(info("David")), LiveLoad.ReadyRecipe(info("Red Bull"))))
        }

    @Test
    fun `timeout invalid media and unsupported route each advance to the next candidate`() =
        runTest {
            val errorCodes =
                listOf(
                    PlaybackException.ERROR_CODE_TIMEOUT,
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                    PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
                    PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
                    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
                    PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
                    PlaybackException.ERROR_CODE_NOT_SUPPORTED,
                )
            for (errorCode in errorCodes) {
                val events = ArrayList<String>()
                val plans = listOf(resolved(versusRequest(), "David"), resolved(ultimediaRequest(), "Ultimedia"))
                val harness = RecordingHarness(readyResolver(events), events)
                val recovery = LiveRecipePlaybackRecovery()
                recovery.start(plans)
                harness.loader.loadRecipePlan(plans, 0, onPlanReady = recovery::onPlanReady)

                val decision = recovery.onPlaybackError(errorCode)
                assertThat(decision).isEqualTo(LiveRecipePlaybackDecision.Continue(plans, 1))
                harness.loader.loadRecipePlan(
                    plans,
                    0,
                    startIndex = (decision as LiveRecipePlaybackDecision.Continue).startIndex,
                    onPlanReady = recovery::onPlanReady,
                )

                assertThat(events.filter { it.startsWith("play:") }).hasSize(2)
                assertThat(harness.played.map { it.first })
                    .containsExactly(
                        AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA,
                        AnantPlayRecipeCatalog.RECIPE_ULTIMEDIA,
                    ).inOrder()
                assertThat(harness.loads.last()).isEqualTo(LiveLoad.ReadyRecipe(info("Ultimedia")))
            }
        }

    @Test
    fun `four unusable candidates are each tried once and the last failure is reported`() =
        runTest {
            val events = ArrayList<String>()
            val plans = fourPlans()
            val harness = RecordingHarness(readyResolver(events), events)
            val recovery = LiveRecipePlaybackRecovery()
            recovery.start(plans)
            val errors =
                listOf(
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                    PlaybackException.ERROR_CODE_TIMEOUT,
                    PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
                    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
                )

            for ((index, errorCode) in errors.withIndex()) {
                harness.loader.loadRecipePlan(plans, 0, startIndex = index, onPlanReady = recovery::onPlanReady)
                val decision = recovery.onPlaybackError(errorCode)
                if (index < errors.lastIndex) {
                    assertThat(decision).isEqualTo(LiveRecipePlaybackDecision.Continue(plans, index + 1))
                } else {
                    assertThat(decision).isEqualTo(LiveRecipePlaybackDecision.Stop(LiveFailure.INVALID_RESPONSE))
                }
            }

            assertThat(events.filter { it.startsWith("resolve:") }).hasSize(4)
            assertThat(events.filter { it.startsWith("play:") }).hasSize(4)
            assertThat(harness.played.map { it.first }.toSet()).hasSize(4)
            assertThat(harness.loads).hasSize(4)
            assertThat(harness.loads.last()).isInstanceOf(LiveLoad.ReadyRecipe::class.java)
        }

    @Test
    fun `six requested plans never exceed the four attempt bound`() =
        runTest {
            val events = ArrayList<String>()
            val plans =
                fourPlans() +
                    resolved(request(AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA, "fifth"), "Fifth") +
                    resolved(request(AnantPlayRecipeCatalog.RECIPE_ULTIMEDIA, "sixth"), "Sixth")
            val harness = RecordingHarness(readyResolver(events), events)
            val recovery = LiveRecipePlaybackRecovery()
            recovery.start(plans)
            var startIndex = 0
            var attempts = 0
            while (true) {
                harness.loader.loadRecipePlan(
                    plans,
                    0,
                    startIndex = startIndex,
                    onPlanReady = recovery::onPlanReady,
                )
                attempts++
                val decision = recovery.onPlaybackError(PlaybackException.ERROR_CODE_TIMEOUT)
                if (decision is LiveRecipePlaybackDecision.Continue) {
                    startIndex = decision.startIndex
                } else {
                    assertThat(decision).isEqualTo(LiveRecipePlaybackDecision.Stop(LiveFailure.NETWORK))
                    break
                }
            }

            assertThat(attempts).isEqualTo(4)
            assertThat(harness.played).hasSize(4)
            assertThat(events.filter { it.startsWith("resolve:") }).hasSize(4)
        }

    @Test
    fun `single manual candidate stops with its accurate failure and device errors stay terminal`() =
        runTest {
            val events = ArrayList<String>()
            val plans = listOf(resolved(versusRequest(), "David"), resolved(ultimediaRequest(), "Ultimedia"))
            val harness = RecordingHarness(readyResolver(events), events)
            val manual = LiveRecipePlaybackRecovery()
            manual.start(plans.take(1))
            harness.loader.loadRecipePlan(plans.take(1), 0, onPlanReady = manual::onPlanReady)

            assertThat(manual.onPlaybackError(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT))
                .isEqualTo(LiveRecipePlaybackDecision.Stop(LiveFailure.NETWORK))
            assertThat(events)
                .containsExactly(
                    "resolve:${AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA}",
                    "play:${AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA}",
                ).inOrder()
            assertThat(harness.played).hasSize(1)

            val device = LiveRecipePlaybackRecovery()
            device.start(plans)
            device.onPlanReady(0)
            for (errorCode in listOf(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, PlaybackException.ERROR_CODE_DRM_CONTENT_ERROR)) {
                assertThat(device.onPlaybackError(errorCode))
                    .isEqualTo(LiveRecipePlaybackDecision.Stop(LiveFailure.PLAYBACK))
            }
        }

    @Test
    fun `fallback resolution failure is published instead of a generic playback error`() =
        runTest {
            val events = ArrayList<String>()
            val plans = listOf(resolved(versusRequest(), "David"), resolved(ultimediaRequest(), "Ultimedia"))
            val harness =
                RecordingHarness(
                    readyResolver(
                        events,
                        overrides =
                            mapOf(
                                AnantPlayRecipeCatalog.RECIPE_ULTIMEDIA to
                                    VideoRecipeResolution.Failed(VideoRecipeFailure.REFUSED),
                            ),
                    ),
                    events,
                )
            val recovery = LiveRecipePlaybackRecovery()
            recovery.start(plans)
            harness.loader.loadRecipePlan(plans, 0, onPlanReady = recovery::onPlanReady)
            val decision =
                recovery.onPlaybackError(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
                    as LiveRecipePlaybackDecision.Continue

            harness.loader.loadRecipePlan(
                decision.plans,
                0,
                startIndex = decision.startIndex,
                onPlanReady = recovery::onPlanReady,
            )

            assertThat(events)
                .containsExactly(
                    "resolve:${AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA}",
                    "play:${AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA}",
                    "resolve:${AnantPlayRecipeCatalog.RECIPE_ULTIMEDIA}",
                ).inOrder()
            assertThat(harness.played).hasSize(1)
            assertThat(harness.loads)
                .isEqualTo(
                    listOf(
                        LiveLoad.ReadyRecipe(info("David")),
                        LiveLoad.Failed(LiveFailure.REFUSED, isRecipe = true),
                    ),
                )
        }

    @Test
    fun `unsupported resolution failure falls through to the next verified plan`() =
        runTest {
            val events = ArrayList<String>()
            val plans = listOf(resolved(versusRequest(), "David"), resolved(ultimediaRequest(), "Ultimedia"))
            val harness =
                RecordingHarness(
                    readyResolver(
                        events,
                        overrides =
                            mapOf(
                                AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA to
                                    VideoRecipeResolution.Failed(VideoRecipeFailure.UNSUPPORTED),
                            ),
                    ),
                    events,
                )

            harness.loader.loadRecipePlan(plans, 0)

            assertThat(events)
                .containsExactly(
                    "resolve:${AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA}",
                    "resolve:${AnantPlayRecipeCatalog.RECIPE_ULTIMEDIA}",
                    "play:${AnantPlayRecipeCatalog.RECIPE_ULTIMEDIA}",
                ).inOrder()
            assertThat(harness.played.single().first).isEqualTo(AnantPlayRecipeCatalog.RECIPE_ULTIMEDIA)
            assertThat(harness.loads).isEqualTo(listOf(LiveLoad.ReadyRecipe(info("Ultimedia"))))
        }

    @Test
    fun `cancellation during fallback continuation propagates without playing or publishing`() =
        runTest {
            val events = ArrayList<String>()
            val plans = listOf(resolved(versusRequest(), "David"), resolved(ultimediaRequest(), "Ultimedia"))
            val harness = RecordingHarness(readyResolver(events), events)
            val recovery = LiveRecipePlaybackRecovery()
            recovery.start(plans)
            harness.loader.loadRecipePlan(plans, 0, onPlanReady = recovery::onPlanReady)
            val decision =
                recovery.onPlaybackError(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)
                    as LiveRecipePlaybackDecision.Continue

            val cancelHarness =
                RecordingHarness(
                    VideoRecipeResolver { recipeId, _ ->
                        events += "resolve:$recipeId"
                        throw CancellationException("left the screen")
                    },
                    events,
                )
            var cancellation: Throwable? = null
            try {
                cancelHarness.loader.loadRecipePlan(
                    decision.plans,
                    0,
                    startIndex = decision.startIndex,
                    onPlanReady = recovery::onPlanReady,
                )
            } catch (error: CancellationException) {
                cancellation = error
            }

            assertThat(cancellation).isInstanceOf(CancellationException::class.java)
            assertThat(events.filter { it.startsWith("play:") }).hasSize(1)
            assertThat(cancelHarness.played).isEmpty()
            assertThat(cancelHarness.loads).isEmpty()
        }
}
