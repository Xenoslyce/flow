/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

/** A transient typed reference to an approved provider recipe; it never carries a resolved URL. */
data class VideoRecipePlaybackRequest(
    val recipeId: String,
    val input: VideoRecipeInput,
    val expectedContentId: String? = null,
)

internal const val RECIPE_KIND_TITLE = "title"
internal const val RECIPE_KIND_LIVE = "live"
internal const val RECIPE_KIND_EPISODE = "episode"

internal fun VideoRecipeInput.playbackKind(): String? =
    when (this) {
        is VideoRecipeInput.Title -> RECIPE_KIND_TITLE
        is VideoRecipeInput.Live -> RECIPE_KIND_LIVE
        is VideoRecipeInput.Episode -> RECIPE_KIND_EPISODE
        is VideoRecipeInput.Browse -> null
    }

internal fun parseVideoRecipePlaybackRequest(
    recipeId: String?,
    kind: String?,
    category: String?,
    targetId: String?,
    expectedContentId: String? = null,
    episodeName: String? = null,
): VideoRecipePlaybackRequest? {
    val id = recipeId?.takeIf(String::isNotBlank) ?: return null
    val selectedCategory = VideoBrowseCategory.entries.firstOrNull { it.name == category } ?: return null
    val target = targetId?.takeIf(String::isNotBlank) ?: return null
    val expected = expectedContentId?.takeIf(String::isNotBlank)
    val input =
        when (kind) {
            RECIPE_KIND_TITLE -> {
                VideoRecipeInput.Title(category = selectedCategory, titleId = target)
            }

            RECIPE_KIND_LIVE -> {
                VideoRecipeInput.Live(category = selectedCategory, eventId = target)
            }

            RECIPE_KIND_EPISODE -> {
                if (id != ArrowTvEpisodeRoute.RECIPE_ID) return null
                if (selectedCategory != VideoBrowseCategory.TV_SERIES) return null
                if (!isSafeArrowTvTmdbId(target)) return null
                val position = expected ?: return null
                if (!isArrowTvEpisodePosition(position)) return null
                val name = episodeName?.takeIf(String::isNotBlank) ?: return null
                if (!isSafeArrowTvEpisodeName(name)) return null
                return VideoRecipePlaybackRequest(
                    recipeId = id,
                    input =
                        VideoRecipeInput.Episode(
                            category = selectedCategory,
                            titleId = target,
                            episodeId = position,
                            episodeName = name,
                        ),
                    expectedContentId = position,
                )
            }

            else -> {
                return null
            }
        }
    val nativeProvider = NativeVideoProviderRegistry.providerForRecipeId(id)
    if (nativeProvider != null) {
        if (nativeProvider.rightsReviewRequired) return null
        if (!NativeVideoProviderRegistry.supports(nativeProvider, input)) return null
        if (!isSafeNativeTargetId(target)) return null
        if (expected == null || !isSafeNativeExpectedContentId(expected)) return null
        return VideoRecipePlaybackRequest(recipeId = id, input = input, expectedContentId = expected)
    }
    val request = VideoRecipePlaybackRequest(recipeId = id, input = input, expectedContentId = expected)
    if (expected != null) {
        if (id != AnantPlayRecipeCatalog.RECIPE_RED_BULL || input !is VideoRecipeInput.Title) return null
        if (!isSupportedRedBullCategory(selectedCategory)) return null
        if (!isSafeRedBullStableId(target) || !isRedBullContentId(expected)) return null
        return request
    }
    if (AnantPlayRecipeCatalog.playableStreamFor(request.recipeId, request.input) == null) return null
    return request
}
