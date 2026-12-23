/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.live

import androidx.lifecycle.SavedStateHandle
import io.github.aedev.flow.data.video.browse.NativeProviderCatalogDiscovery
import io.github.aedev.flow.data.video.browse.RedBullCatalogDiscovery
import io.github.aedev.flow.data.video.browse.VideoRecipePlaybackRequest
import io.github.aedev.flow.data.video.browse.parseVideoRecipePlaybackRequest

internal class LiveRecipeRouteState(
    savedStateHandle: SavedStateHandle,
    nativeDiscovery: NativeProviderCatalogDiscovery?,
    catalogDiscovery: RedBullCatalogDiscovery?,
) {
    val rawRecipeId: String? = savedStateHandle.get<String>(LiveStreamViewModel.ARG_RECIPE_ID)

    val request: VideoRecipePlaybackRequest? =
        parseVideoRecipePlaybackRequest(
            recipeId = savedStateHandle.get<String>(LiveStreamViewModel.ARG_RECIPE_ID),
            kind = savedStateHandle.get<String>(LiveStreamViewModel.ARG_RECIPE_KIND),
            category = savedStateHandle.get<String>(LiveStreamViewModel.ARG_RECIPE_CATEGORY),
            targetId = savedStateHandle.get<String>(LiveStreamViewModel.ARG_RECIPE_TARGET),
            expectedContentId = savedStateHandle.get<String>(LiveStreamViewModel.ARG_RECIPE_EXPECTED_CONTENT_ID),
        )

    val isRecipeMode: Boolean =
        savedStateHandle.get<String>(LiveStreamViewModel.ARG_RECIPE_ID) != null ||
            savedStateHandle.get<String>(LiveStreamViewModel.ARG_RECIPE_KIND) != null ||
            savedStateHandle.get<String>(LiveStreamViewModel.ARG_RECIPE_CATEGORY) != null ||
            savedStateHandle.get<String>(LiveStreamViewModel.ARG_RECIPE_TARGET) != null ||
            savedStateHandle.get<String>(LiveStreamViewModel.ARG_RECIPE_EXPECTED_CONTENT_ID) != null

    val initialInfo: LiveRecipeInfo? =
        request?.let { initialLiveRecipeInfo(it, nativeDiscovery, catalogDiscovery) }
}
