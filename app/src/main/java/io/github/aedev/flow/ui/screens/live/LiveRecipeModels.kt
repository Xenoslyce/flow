/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.live

import io.github.aedev.flow.data.live.LiveStream
import io.github.aedev.flow.data.video.browse.AnantPlayRecipeCatalog
import io.github.aedev.flow.data.video.browse.NativeProviderCatalogDiscovery
import io.github.aedev.flow.data.video.browse.NativeVideoProviderRegistry
import io.github.aedev.flow.data.video.browse.RedBullCatalogDiscovery
import io.github.aedev.flow.data.video.browse.VideoEntryAvailability
import io.github.aedev.flow.data.video.browse.VideoEntryFormat
import io.github.aedev.flow.data.video.browse.VideoRecipeInput
import io.github.aedev.flow.data.video.browse.VideoRecipePlaybackRequest

/** Loading a channel or recipe: still looking, playing, or why not. */
sealed interface LiveLoad {
    data object Loading : LiveLoad

    data class Ready(
        val stream: LiveStream,
    ) : LiveLoad

    data class ReadyRecipe(
        val recipe: LiveRecipeInfo,
    ) : LiveLoad

    data class Failed(
        val reason: LiveFailure,
        val isRecipe: Boolean = false,
    ) : LiveLoad
}

enum class LiveFailure {
    OFFLINE,
    NOT_FOUND,
    REFUSED,
    NETWORK,
    UNAVAILABLE,
    RIGHTS_REVIEW_REQUIRED,
    LOGIN_REQUIRED,
    INVALID_RESPONSE,
    PLAYBACK,
}

/** Display metadata for an approved typed recipe; it never carries a resolved stream URL. */
data class LiveRecipeInfo(
    val title: String,
    val channelName: String,
    val format: VideoEntryFormat,
    val availability: VideoEntryAvailability,
) {
    val isLive: Boolean get() = availability == VideoEntryAvailability.LIVE
}

internal fun initialLiveRecipeInfo(
    request: VideoRecipePlaybackRequest,
    nativeDiscovery: NativeProviderCatalogDiscovery?,
    catalogDiscovery: RedBullCatalogDiscovery?,
): LiveRecipeInfo? {
    if (request.input is VideoRecipeInput.Episode) {
        return initialEpisodeRouteRecipeInfo(request)
    }
    val staticEntry = AnantPlayRecipeCatalog.playableStreamFor(request.recipeId, request.input)
    val nativeProvider = NativeVideoProviderRegistry.providerForRecipeId(request.recipeId)
    return when {
        staticEntry != null -> {
            LiveRecipeInfo(
                title = staticEntry.title,
                channelName = staticEntry.channelName,
                format = staticEntry.format,
                availability = staticEntry.availability,
            )
        }

        nativeProvider != null -> {
            if (nativeProvider.rightsReviewRequired) {
                null
            } else {
                request.expectedContentId
                    ?.let { expected ->
                        nativeDiscovery?.cachedRecord(
                            recipeId = request.recipeId,
                            input = request.input,
                            expectedContentId = expected,
                            allowRightsReview = false,
                        )
                    }?.let { record ->
                        LiveRecipeInfo(
                            title = record.title,
                            channelName = record.channelName,
                            format = record.format,
                            availability = record.availability,
                        )
                    }
            }
        }

        else -> {
            request.expectedContentId
                ?.let { expected ->
                    catalogDiscovery?.cachedPlayableRecord(request.recipeId, request.input, expected)
                }?.let { record ->
                    LiveRecipeInfo(
                        title = record.title,
                        channelName = record.channelName,
                        format = record.format,
                        availability = record.availability,
                    )
                }
        }
    }
}
