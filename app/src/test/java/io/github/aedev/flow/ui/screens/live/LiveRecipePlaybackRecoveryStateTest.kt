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
import io.github.aedev.flow.data.video.browse.VideoRecipeInput
import io.github.aedev.flow.data.video.browse.VideoRecipePlaybackRequest
import org.junit.Test

class LiveRecipePlaybackRecoveryStateTest {
    private fun plan(
        recipeId: String,
        targetId: String,
        category: VideoBrowseCategory = VideoBrowseCategory.MOVIES,
    ): LiveRecipeStartPlan.Resolved {
        val request = VideoRecipePlaybackRequest(recipeId, VideoRecipeInput.Title(category, targetId))
        return LiveRecipeStartPlan.Resolved(
            request = request,
            info =
                LiveRecipeInfo(
                    title = targetId,
                    channelName = "Channel",
                    format = VideoEntryFormat.ORIGINAL_VOD,
                    availability = VideoEntryAvailability.PLAYABLE,
                ),
            isDiscovered = false,
        )
    }

    private fun plans(): List<LiveRecipeStartPlan> =
        listOf(
            plan(AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA, "david"),
            plan(AnantPlayRecipeCatalog.RECIPE_ULTIMEDIA, "3m50u3f"),
            plan(AnantPlayRecipeCatalog.RECIPE_RED_BULL, "red-bull-bc-one-world-final-2026-toronto"),
        )

    @Test
    fun `exhausted plans stay stopped and a fresh start resets recovery state`() {
        val plans = plans().take(2)
        val recovery = LiveRecipePlaybackRecovery()
        recovery.start(plans)
        recovery.onPlanReady(1)

        val stopped =
            recovery.onPlaybackError(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)

        assertThat(stopped).isEqualTo(LiveRecipePlaybackDecision.Stop(LiveFailure.NETWORK))
        assertThat(recovery.onPlaybackError(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT))
            .isEqualTo(stopped)

        recovery.start(plans)
        assertThat(recovery.onPlaybackError(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT))
            .isEqualTo(LiveRecipePlaybackDecision.Stop(LiveFailure.PLAYBACK))
        recovery.onPlanReady(0)
        assertThat(recovery.onPlaybackError(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT))
            .isEqualTo(LiveRecipePlaybackDecision.Continue(plans, 1))
    }

    @Test
    fun `duplicate errors before the next plan is ready do not skip a candidate`() {
        val plans = plans()
        val recovery = LiveRecipePlaybackRecovery()
        recovery.start(plans)
        recovery.onPlanReady(0)

        assertThat(recovery.onPlaybackError(PlaybackException.ERROR_CODE_TIMEOUT))
            .isEqualTo(LiveRecipePlaybackDecision.Continue(plans, 1))
        assertThat(recovery.onPlaybackError(PlaybackException.ERROR_CODE_TIMEOUT))
            .isEqualTo(LiveRecipePlaybackDecision.Stop(LiveFailure.PLAYBACK))

        recovery.onPlanReady(1)
        assertThat(recovery.onPlaybackError(PlaybackException.ERROR_CODE_TIMEOUT))
            .isEqualTo(LiveRecipePlaybackDecision.Continue(plans, 2))
    }
}
