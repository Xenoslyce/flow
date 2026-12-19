/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.video.browse.AnantPlayRecipeCatalog
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.VideoCatalogEntry
import io.github.aedev.flow.data.video.browse.VideoCatalogPlayback
import io.github.aedev.flow.data.video.browse.VideoEntryAvailability
import io.github.aedev.flow.data.video.browse.VideoRecipeInput
import org.junit.Test

class VideoBrowseRecipePlaybackTest {
    @Test
    fun `recipe playback is opt-in and covers exactly the six approved streams`() {
        val expected =
            listOf(
                Expected(
                    AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA,
                    VideoBrowseCategory.MOVIES,
                    VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "david"),
                ),
                Expected(
                    AnantPlayRecipeCatalog.RECIPE_ULTIMEDIA,
                    VideoBrowseCategory.MOVIES,
                    VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "3m50u3f"),
                ),
                Expected(
                    AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                    VideoBrowseCategory.TV_SERIES,
                    VideoRecipeInput.Title(
                        VideoBrowseCategory.TV_SERIES,
                        "red-bull-setlist-2026-chicago-feat-lil-yachty",
                    ),
                ),
                Expected(
                    AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                    VideoBrowseCategory.TV_SERIES,
                    VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, "planet-zebulon-mixtape"),
                ),
                Expected(
                    AnantPlayRecipeCatalog.RECIPE_RETROSTRANGE,
                    VideoBrowseCategory.LIVE_TV,
                    VideoRecipeInput.Live(VideoBrowseCategory.LIVE_TV, "retrostrange-tv"),
                ),
                Expected(
                    AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                    VideoBrowseCategory.SPORTS,
                    VideoRecipeInput.Title(
                        VideoBrowseCategory.SPORTS,
                        "red-bull-bc-one-world-final-2026-toronto",
                    ),
                ),
            )
        val catalogRecipeEntries =
            VideoBrowseCategory.entries
                .flatMap { category ->
                    AnantPlayRecipeCatalog.recipeIdsFor(category).flatMap { recipeId ->
                        AnantPlayRecipeCatalog.entriesFor(
                            recipeId = recipeId,
                            input = VideoRecipeInput.Browse(category, ""),
                        )
                    }
                }.filter { it.playback is VideoCatalogPlayback.AnantPlayRecipeStream }
        assertThat(catalogRecipeEntries).hasSize(6)
        assertThat(
            catalogRecipeEntries.map { entry ->
                val stream = entry.playback as VideoCatalogPlayback.AnantPlayRecipeStream
                Triple(stream.recipeId, stream.input.category, stream.input.targetId())
            },
        ).containsExactlyElementsIn(
            expected.map { Triple(it.recipeId, it.input.category, it.input.targetId()) },
        )

        for (item in expected) {
            val entry =
                checkNotNull(AnantPlayRecipeCatalog.playableStreamFor(item.recipeId, item.input))
            val playback = entry.playback as VideoCatalogPlayback.AnantPlayRecipeStream
            assertThat(playback.recipeId).isEqualTo(item.recipeId)
            assertThat(playback.input).isEqualTo(item.input)

            assertThat(entry.browsePlaybackAction()).isNull()
            assertThat(entry.visibleAvailability()).isEqualTo(VideoEntryAvailability.UNAVAILABLE)

            assertThat(entry.browsePlaybackAction(allowRecipePlayback = true))
                .isEqualTo(VideoBrowsePlaybackAction.PlayRecipe(item.recipeId, item.input))
            assertThat(entry.visibleAvailability(allowRecipePlayback = true)).isEqualTo(entry.availability)
        }
    }

    @Test
    fun `unavailable metadata stays non-playable even with recipe capability enabled`() {
        val cineverse =
            AnantPlayRecipeCatalog
                .entriesFor(
                    recipeId = AnantPlayRecipeCatalog.RECIPE_CINEVERSE,
                    input = VideoRecipeInput.Browse(VideoBrowseCategory.TV_SERIES, ""),
                ).single()
        assertThat(cineverse.playback).isEqualTo(VideoCatalogPlayback.Unavailable)
        assertThat(cineverse.availability).isEqualTo(VideoEntryAvailability.UNAVAILABLE)

        assertThat(cineverse.browsePlaybackAction(allowRecipePlayback = true)).isNull()
        assertThat(cineverse.visibleAvailability(allowRecipePlayback = true))
            .isEqualTo(VideoEntryAvailability.UNAVAILABLE)
    }

    @Test
    fun `upcoming rows stay upcoming with recipe capability enabled`() {
        val entry =
            VideoCatalogEntry(
                key = "recipe:upcoming",
                thumbnailId = "upcoming",
                title = "Upcoming recipe",
                channelName = "Provider",
                thumbnailUrl = "",
                durationSeconds = 0,
                availability = VideoEntryAvailability.UPCOMING,
                playback =
                    VideoCatalogPlayback.AnantPlayRecipeStream(
                        recipeId = AnantPlayRecipeCatalog.RECIPE_RETROSTRANGE,
                        input = VideoRecipeInput.Live(VideoBrowseCategory.LIVE_TV, "retrostrange-tv"),
                    ),
            )

        assertThat(entry.browsePlaybackAction(allowRecipePlayback = true)).isNull()
        assertThat(entry.visibleAvailability(allowRecipePlayback = true))
            .isEqualTo(VideoEntryAvailability.UPCOMING)
    }

    private data class Expected(
        val recipeId: String,
        val category: VideoBrowseCategory,
        val input: VideoRecipeInput,
    )

    private fun VideoRecipeInput.targetId(): String =
        when (this) {
            is VideoRecipeInput.Title -> titleId
            is VideoRecipeInput.Live -> eventId
            is VideoRecipeInput.Episode -> episodeId
            is VideoRecipeInput.Browse -> query
        }
}
