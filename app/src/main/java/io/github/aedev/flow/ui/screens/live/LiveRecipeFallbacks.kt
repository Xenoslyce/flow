/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.live

import io.github.aedev.flow.data.video.browse.ArrowTvEpisodeRoute
import io.github.aedev.flow.data.video.browse.MAX_VERIFIED_PLAYBACK_ATTEMPTS
import io.github.aedev.flow.data.video.browse.NativeVideoProviderRegistry
import io.github.aedev.flow.data.video.browse.RECIPE_KIND_TITLE
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.VideoRecipeInput
import io.github.aedev.flow.data.video.browse.VideoRecipePlaybackRequest
import io.github.aedev.flow.data.video.browse.isSafeNativeExpectedContentId
import io.github.aedev.flow.data.video.browse.parseVideoRecipePlaybackRequest

private const val FALLBACK_FIELD_SEPARATOR = ","
private const val FALLBACK_ENTRY_SEPARATOR = ";"
private const val FALLBACK_FIELD_COUNT = 5

/**
 * Encodes the verified fallback provider targets carried with a Play route. Every fallback must be
 * a native title request for the same selection kind and category as the primary request.
 */
internal fun encodeLiveRecipeFallbacks(
    primary: VideoRecipePlaybackRequest,
    fallbacks: List<VideoRecipePlaybackRequest>,
): String? {
    if (fallbacks.size >= MAX_VERIFIED_PLAYBACK_ATTEMPTS) return null
    val seen = HashSet<VideoRecipePlaybackRequest>()
    val entries = ArrayList<String>(fallbacks.size)
    for (fallback in fallbacks) {
        if (fallback == primary || !seen.add(fallback)) return null
        if (!isAllowedLiveRecipeFallback(primary, fallback)) return null
        val title = fallback.input as? VideoRecipeInput.Title ?: return null
        val expected = fallback.expectedContentId ?: return null
        entries +=
            listOf(
                fallback.recipeId,
                RECIPE_KIND_TITLE,
                title.category.name,
                title.titleId,
                expected,
            ).joinToString(FALLBACK_FIELD_SEPARATOR) { field -> RecipeFieldCodec.encode(field) }
    }
    return entries.joinToString(FALLBACK_ENTRY_SEPARATOR)
}

/**
 * Parses the route's fallback argument, refusing malformed entries, duplicates, the primary
 * request itself, and anything that is not a native title target for the primary selection.
 */
internal fun parseLiveRecipeFallbacks(
    raw: String?,
    primary: VideoRecipePlaybackRequest,
): List<VideoRecipePlaybackRequest>? {
    if (raw == null) return emptyList()
    if (raw.isEmpty()) return null
    val entries = raw.split(FALLBACK_ENTRY_SEPARATOR)
    if (entries.size >= MAX_VERIFIED_PLAYBACK_ATTEMPTS) return null
    val parsed = ArrayList<VideoRecipePlaybackRequest>(entries.size)
    for (entry in entries) {
        val fields = entry.split(FALLBACK_FIELD_SEPARATOR, limit = FALLBACK_FIELD_COUNT)
        if (fields.size != FALLBACK_FIELD_COUNT) return null
        val decoded = fields.map { field -> RecipeFieldCodec.decode(field) ?: return null }
        if (decoded.any(String::isEmpty)) return null
        if (decoded[1] != RECIPE_KIND_TITLE) return null
        val request =
            parseVideoRecipePlaybackRequest(
                recipeId = decoded[0],
                kind = decoded[1],
                category = decoded[2],
                targetId = decoded[3],
                expectedContentId = decoded[4],
            ) ?: return null
        if (request == primary || parsed.contains(request)) return null
        if (!isAllowedLiveRecipeFallback(primary, request)) return null
        parsed += request
    }
    return parsed
}

private fun isAllowedLiveRecipeFallback(
    primary: VideoRecipePlaybackRequest,
    fallback: VideoRecipePlaybackRequest,
): Boolean {
    val fallbackInput = fallback.input as? VideoRecipeInput.Title ?: return false
    val expectedCategory =
        when (val primaryInput = primary.input) {
            is VideoRecipeInput.Title -> {
                if (NativeVideoProviderRegistry.providerForRecipeId(primary.recipeId) == null) return false
                primaryInput.category
            }

            is VideoRecipeInput.Episode -> {
                if (primary.recipeId != ArrowTvEpisodeRoute.RECIPE_ID) return false
                if (primaryInput.category != VideoBrowseCategory.TV_SERIES) return false
                VideoBrowseCategory.TV_SERIES
            }

            is VideoRecipeInput.Live, is VideoRecipeInput.Browse -> {
                return false
            }
        }
    if (fallbackInput.category != expectedCategory) return false
    val provider = NativeVideoProviderRegistry.providerForRecipeId(fallback.recipeId) ?: return false
    if (provider.rightsReviewRequired) return false
    if (!NativeVideoProviderRegistry.supports(provider, fallbackInput)) return false
    val expected = fallback.expectedContentId ?: return false
    return isSafeNativeExpectedContentId(expected)
}
