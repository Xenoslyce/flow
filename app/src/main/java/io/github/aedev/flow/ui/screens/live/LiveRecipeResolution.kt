/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.live

import androidx.media3.common.MimeTypes
import io.github.aedev.flow.data.video.browse.AnantPlayRecipeCatalog
import io.github.aedev.flow.data.video.browse.ArrowTvEpisodeRoute
import io.github.aedev.flow.data.video.browse.NativePlaybackFailure
import io.github.aedev.flow.data.video.browse.NativeRevalidationFailure
import io.github.aedev.flow.data.video.browse.NativeVideoFormat
import io.github.aedev.flow.data.video.browse.NativeVideoProvider
import io.github.aedev.flow.data.video.browse.NativeVideoProviderRegistry
import io.github.aedev.flow.data.video.browse.ProviderRevalidationFailure
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.VideoRecipeFailure
import io.github.aedev.flow.data.video.browse.VideoRecipeInput
import io.github.aedev.flow.data.video.browse.VideoRecipePlaybackRequest
import io.github.aedev.flow.data.video.browse.isArrowTvEpisodePosition
import io.github.aedev.flow.data.video.browse.isSafeArrowTvTmdbId

internal sealed interface LiveRecipeStartPlan {
    data class Failed(
        val failure: LiveFailure,
    ) : LiveRecipeStartPlan

    data class Native(
        val request: VideoRecipePlaybackRequest,
        val provider: NativeVideoProvider,
    ) : LiveRecipeStartPlan

    data class Resolved(
        val request: VideoRecipePlaybackRequest,
        val info: LiveRecipeInfo?,
        val isDiscovered: Boolean,
    ) : LiveRecipeStartPlan

    /** An episode-route request (ArrowTV's b40c00b8 today), resolved live on tap. */
    data class EpisodeRoute(
        val request: VideoRecipePlaybackRequest,
    ) : LiveRecipeStartPlan
}

internal fun prepareLiveRecipeStart(
    rawRecipeId: String?,
    request: VideoRecipePlaybackRequest?,
    recipe: LiveRecipeInfo?,
): LiveRecipeStartPlan {
    if (request == null) {
        val rightsGated =
            rawRecipeId
                ?.let(NativeVideoProviderRegistry::providerForRecipeId)
                ?.rightsReviewRequired == true
        return LiveRecipeStartPlan.Failed(
            if (rightsGated) LiveFailure.RIGHTS_REVIEW_REQUIRED else LiveFailure.UNAVAILABLE,
        )
    }
    if (request.recipeId == ArrowTvEpisodeRoute.RECIPE_ID) {
        return prepareEpisodeRouteStart(request)
    }
    val nativeProvider = NativeVideoProviderRegistry.providerForRecipeId(request.recipeId)
    if (nativeProvider != null) {
        return LiveRecipeStartPlan.Native(request, nativeProvider)
    }
    val staticEntry = AnantPlayRecipeCatalog.playableStreamFor(request.recipeId, request.input)
    val isDiscovered = staticEntry == null && request.expectedContentId != null
    if (staticEntry == null && !isDiscovered) {
        return LiveRecipeStartPlan.Failed(LiveFailure.UNAVAILABLE)
    }
    if (!isDiscovered && recipe == null) {
        return LiveRecipeStartPlan.Failed(LiveFailure.UNAVAILABLE)
    }
    return LiveRecipeStartPlan.Resolved(request, recipe, isDiscovered)
}

/** An episode-route request is valid only in its exact typed shape; anything else is refused. */
private fun prepareEpisodeRouteStart(request: VideoRecipePlaybackRequest): LiveRecipeStartPlan {
    val input =
        request.input as? VideoRecipeInput.Episode
            ?: return LiveRecipeStartPlan.Failed(LiveFailure.UNAVAILABLE)
    if (input.category != VideoBrowseCategory.TV_SERIES) {
        return LiveRecipeStartPlan.Failed(LiveFailure.UNAVAILABLE)
    }
    if (!isSafeArrowTvTmdbId(input.titleId)) {
        return LiveRecipeStartPlan.Failed(LiveFailure.UNAVAILABLE)
    }
    if (!isArrowTvEpisodePosition(input.episodeId)) {
        return LiveRecipeStartPlan.Failed(LiveFailure.UNAVAILABLE)
    }
    if (input.episodeName == null) {
        return LiveRecipeStartPlan.Failed(LiveFailure.UNAVAILABLE)
    }
    return LiveRecipeStartPlan.EpisodeRoute(request)
}

internal fun LiveFailure.isRecoverableRecipeFailure(): Boolean =
    when (this) {
        LiveFailure.PLAYBACK,
        LiveFailure.OFFLINE,
        LiveFailure.RIGHTS_REVIEW_REQUIRED,
        -> false

        LiveFailure.NOT_FOUND,
        LiveFailure.REFUSED,
        LiveFailure.NETWORK,
        LiveFailure.UNAVAILABLE,
        LiveFailure.LOGIN_REQUIRED,
        LiveFailure.INVALID_RESPONSE,
        -> true
    }

internal fun recipeFailure(reason: VideoRecipeFailure): LiveFailure =
    when (reason) {
        VideoRecipeFailure.UNKNOWN_RECIPE, VideoRecipeFailure.UNSUPPORTED -> LiveFailure.UNAVAILABLE
        VideoRecipeFailure.NOT_FOUND -> LiveFailure.NOT_FOUND
        VideoRecipeFailure.REFUSED -> LiveFailure.REFUSED
        VideoRecipeFailure.NETWORK -> LiveFailure.NETWORK
        VideoRecipeFailure.INVALID_RESPONSE -> LiveFailure.INVALID_RESPONSE
        VideoRecipeFailure.PLAYBACK -> LiveFailure.PLAYBACK
    }

internal fun nativeFailure(
    provider: NativeVideoProvider,
    failure: LiveFailure,
): LiveFailure =
    if (provider == NativeVideoProvider.OK_RU && failure == LiveFailure.REFUSED) {
        LiveFailure.LOGIN_REQUIRED
    } else {
        failure
    }

internal fun nativeRevalidationFailure(reason: NativeRevalidationFailure): LiveFailure =
    when (reason) {
        NativeRevalidationFailure.UNKNOWN_RECIPE,
        NativeRevalidationFailure.UNSUPPORTED,
        NativeRevalidationFailure.INVALID_ID,
        -> {
            LiveFailure.UNAVAILABLE
        }

        NativeRevalidationFailure.RIGHTS_REVIEW_REQUIRED -> {
            LiveFailure.RIGHTS_REVIEW_REQUIRED
        }

        NativeRevalidationFailure.NOT_FOUND -> {
            LiveFailure.NOT_FOUND
        }

        NativeRevalidationFailure.METADATA_MISMATCH,
        NativeRevalidationFailure.NOT_PLAYABLE,
        NativeRevalidationFailure.INVALID_RESPONSE,
        -> {
            LiveFailure.INVALID_RESPONSE
        }

        NativeRevalidationFailure.REFUSED -> {
            LiveFailure.REFUSED
        }

        NativeRevalidationFailure.NETWORK -> {
            LiveFailure.NETWORK
        }
    }

internal fun nativePlaybackFailure(reason: NativePlaybackFailure): LiveFailure =
    when (reason) {
        NativePlaybackFailure.UNKNOWN_PROVIDER,
        NativePlaybackFailure.UNSUPPORTED_INPUT,
        NativePlaybackFailure.INVALID_ID,
        NativePlaybackFailure.LICENSE_NOT_ALLOWED,
        NativePlaybackFailure.GEO_RESTRICTED,
        NativePlaybackFailure.EMBED_NOT_ALLOWED,
        NativePlaybackFailure.AGE_RESTRICTED,
        NativePlaybackFailure.RIGHTS_WINDOW_CLOSED,
        NativePlaybackFailure.NOT_PUBLIC,
        -> {
            LiveFailure.UNAVAILABLE
        }

        NativePlaybackFailure.RIGHTS_REVIEW_REQUIRED -> {
            LiveFailure.RIGHTS_REVIEW_REQUIRED
        }

        NativePlaybackFailure.NOT_FOUND -> {
            LiveFailure.NOT_FOUND
        }

        NativePlaybackFailure.REFUSED -> {
            LiveFailure.REFUSED
        }

        NativePlaybackFailure.NETWORK -> {
            LiveFailure.NETWORK
        }

        NativePlaybackFailure.INVALID_RESPONSE -> {
            LiveFailure.INVALID_RESPONSE
        }
    }

internal fun discoveryFailure(reason: ProviderRevalidationFailure): LiveFailure =
    when (reason) {
        ProviderRevalidationFailure.UNKNOWN_RECIPE,
        ProviderRevalidationFailure.UNSUPPORTED,
        ProviderRevalidationFailure.INVALID_ID,
        -> {
            LiveFailure.UNAVAILABLE
        }

        ProviderRevalidationFailure.NOT_FOUND -> {
            LiveFailure.NOT_FOUND
        }

        ProviderRevalidationFailure.METADATA_MISMATCH,
        ProviderRevalidationFailure.NOT_PLAYABLE,
        -> {
            LiveFailure.INVALID_RESPONSE
        }

        ProviderRevalidationFailure.REFUSED -> {
            LiveFailure.REFUSED
        }

        ProviderRevalidationFailure.NETWORK -> {
            LiveFailure.NETWORK
        }

        ProviderRevalidationFailure.INVALID_RESPONSE -> {
            LiveFailure.INVALID_RESPONSE
        }
    }

internal fun nativePlaybackMimeType(format: NativeVideoFormat): String =
    when (format) {
        NativeVideoFormat.HLS_TS, NativeVideoFormat.HLS_FMP4 -> MimeTypes.APPLICATION_M3U8
        NativeVideoFormat.PROGRESSIVE_MP4 -> MimeTypes.VIDEO_MP4
    }
