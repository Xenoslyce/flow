/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class VideoRecipePlaybackValidationTest {
    @Test
    fun `parser accepts all six approved playable original recipes`() {
        val valid =
            listOf(
                Triple(AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA, VideoBrowseCategory.MOVIES, "title") to "david",
                Triple(AnantPlayRecipeCatalog.RECIPE_ULTIMEDIA, VideoBrowseCategory.MOVIES, "title") to "3m50u3f",
                Triple(
                    AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                    VideoBrowseCategory.TV_SERIES,
                    "title",
                ) to "red-bull-setlist-2026-chicago-feat-lil-yachty",
                Triple(AnantPlayRecipeCatalog.RECIPE_RED_BULL, VideoBrowseCategory.TV_SERIES, "title") to
                    "planet-zebulon-mixtape",
                Triple(AnantPlayRecipeCatalog.RECIPE_RETROSTRANGE, VideoBrowseCategory.LIVE_TV, "live") to
                    "retrostrange-tv",
                Triple(AnantPlayRecipeCatalog.RECIPE_RED_BULL, VideoBrowseCategory.SPORTS, "title") to
                    "red-bull-bc-one-world-final-2026-toronto",
            )

        for ((spec, targetId) in valid) {
            val (recipeId, category, kind) = spec
            val parsed = parseVideoRecipePlaybackRequest(recipeId, kind, category.name, targetId)
            assertThat(parsed).isNotNull()
            assertThat(parsed!!.recipeId).isEqualTo(recipeId)
            assertThat(parsed.input.category).isEqualTo(category)
            if (kind == "live") {
                assertThat(parsed.input).isEqualTo(VideoRecipeInput.Live(category, targetId))
            } else {
                assertThat(parsed.input).isEqualTo(VideoRecipeInput.Title(category, targetId))
            }
        }
    }

    @Test
    fun `parser rejects unknown unsupported metadata-only and non-original recipes`() {
        assertThat(parseVideoRecipePlaybackRequest("unknown", "title", "MOVIES", "david")).isNull()
        assertThat(
            parseVideoRecipePlaybackRequest(
                AnantPlayRecipeCatalog.RECIPE_CINEVERSE,
                "title",
                VideoBrowseCategory.TV_SERIES.name,
                "cineverse-tv",
            ),
        ).isNull()
        assertThat(
            parseVideoRecipePlaybackRequest(
                AnantPlayRecipeCatalog.RECIPE_YOUTUBE,
                "title",
                VideoBrowseCategory.MOVIES.name,
                "YYqJMKhaLhk",
            ),
        ).isNull()
    }

    @Test
    fun `parser rejects invalid category kind and target pairs`() {
        assertThat(
            parseVideoRecipePlaybackRequest(
                AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA,
                "title",
                VideoBrowseCategory.ANIME.name,
                "david",
            ),
        ).isNull()
        assertThat(
            parseVideoRecipePlaybackRequest(
                AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA,
                "live",
                VideoBrowseCategory.MOVIES.name,
                "david",
            ),
        ).isNull()
        assertThat(
            parseVideoRecipePlaybackRequest(
                AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA,
                "title",
                VideoBrowseCategory.MOVIES.name,
                "other",
            ),
        ).isNull()
        assertThat(
            parseVideoRecipePlaybackRequest(
                AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                "title",
                VideoBrowseCategory.MOVIES.name,
                "red-bull-setlist-2026-chicago-feat-lil-yachty",
            ),
        ).isNull()
        assertThat(
            parseVideoRecipePlaybackRequest(
                AnantPlayRecipeCatalog.RECIPE_RETROSTRANGE,
                "title",
                VideoBrowseCategory.LIVE_TV.name,
                "retrostrange-tv",
            ),
        ).isNull()
        assertThat(
            parseVideoRecipePlaybackRequest(
                AnantPlayRecipeCatalog.RECIPE_RETROSTRANGE,
                "live",
                VideoBrowseCategory.SPORTS.name,
                "retrostrange-tv",
            ),
        ).isNull()
        assertThat(
            parseVideoRecipePlaybackRequest(
                AnantPlayRecipeCatalog.RECIPE_ULTIMEDIA,
                "title",
                VideoBrowseCategory.MOVIES.name,
                "david",
            ),
        ).isNull()
    }

    @Test
    fun `parser rejects malformed route fields before catalog lookup`() {
        assertThat(parseVideoRecipePlaybackRequest(null, "title", "MOVIES", "david")).isNull()
        assertThat(parseVideoRecipePlaybackRequest(" ", "title", "MOVIES", "david")).isNull()
        assertThat(
            parseVideoRecipePlaybackRequest(AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA, null, "MOVIES", "david"),
        ).isNull()
        assertThat(
            parseVideoRecipePlaybackRequest(AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA, "episode", "MOVIES", "david"),
        ).isNull()
        assertThat(
            parseVideoRecipePlaybackRequest(AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA, "title", "UNKNOWN", "david"),
        ).isNull()
        assertThat(
            parseVideoRecipePlaybackRequest(AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA, "title", "MOVIES", " "),
        ).isNull()
    }
}
