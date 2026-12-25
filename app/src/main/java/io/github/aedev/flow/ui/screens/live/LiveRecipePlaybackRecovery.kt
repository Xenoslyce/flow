/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.live

import androidx.media3.common.PlaybackException
import io.github.aedev.flow.data.video.browse.MAX_VERIFIED_PLAYBACK_ATTEMPTS

internal sealed interface LiveRecipePlaybackDecision {
    data class Continue(
        val plans: List<LiveRecipeStartPlan>,
        val startIndex: Int,
    ) : LiveRecipePlaybackDecision

    data class Stop(
        val failure: LiveFailure,
    ) : LiveRecipePlaybackDecision
}

internal class LiveRecipePlaybackRecovery {
    private var plans: List<LiveRecipeStartPlan> = emptyList()
    private var activeIndex: Int? = null

    fun start(plans: List<LiveRecipeStartPlan>) {
        this.plans = plans.take(MAX_VERIFIED_PLAYBACK_ATTEMPTS)
        activeIndex = null
    }

    fun onPlanReady(index: Int) {
        if (index in plans.indices) activeIndex = index
    }

    fun onPlaybackError(errorCode: Int): LiveRecipePlaybackDecision {
        val failure = livePlaybackFailure(errorCode)
        val index = activeIndex
        if (failure == null || index == null) return LiveRecipePlaybackDecision.Stop(LiveFailure.PLAYBACK)
        val nextIndex = index + 1
        if (nextIndex !in plans.indices) return LiveRecipePlaybackDecision.Stop(failure)
        activeIndex = null
        return LiveRecipePlaybackDecision.Continue(plans, nextIndex)
    }
}

internal fun livePlaybackFailure(errorCode: Int): LiveFailure? =
    when (errorCode) {
        PlaybackException.ERROR_CODE_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        -> LiveFailure.NETWORK

        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> LiveFailure.NOT_FOUND

        PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> LiveFailure.REFUSED

        PlaybackException.ERROR_CODE_NOT_SUPPORTED,
        PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED,
        PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
        -> LiveFailure.INVALID_RESPONSE

        else -> null
    }
