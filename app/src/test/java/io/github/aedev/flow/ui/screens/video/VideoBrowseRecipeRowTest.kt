/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.R
import io.github.aedev.flow.data.video.browse.AnantPlayRecipeCatalog
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.VideoCatalogEntry
import io.github.aedev.flow.data.video.browse.VideoRecipeInput
import io.github.aedev.flow.data.video.browse.VideoRecipePlaybackRequest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp")
class VideoBrowseRecipeRowTest {
    @get:Rule
    val rule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `enabled short film recipe row is clickable and returns the exact typed request`() {
        val entry =
            AnantPlayRecipeCatalog
                .entriesFor(
                    AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA,
                    VideoRecipeInput.Browse(VideoBrowseCategory.MOVIES, ""),
                ).single()
        val requests = ArrayList<VideoRecipePlaybackRequest>()
        var videoClicks = 0
        var playlistClicks = 0

        rule.setContent {
            MaterialTheme {
                VideoBrowseGroupRow(
                    group = groupVideoBrowseEntries(listOf(entry)).single(),
                    onVideoClick = { videoClicks++ },
                    onPlaylistClick = { playlistClicks++ },
                    onRecipePlay = { requests += it },
                )
            }
        }

        rule.onNodeWithText("David").assertHasClickAction().performClick()
        rule
            .onNodeWithText(
                listOf(
                    context.getString(R.string.video_browse_availability_playable),
                    context.getString(R.string.video_format_short_film),
                    context.getString(R.string.video_origin_original_provider),
                ).joinToString(" · "),
            ).assertExists()
        rule
            .onNodeWithText(context.getString(R.string.video_browse_availability_unavailable))
            .assertDoesNotExist()
        assertThat(requests)
            .containsExactly(
                VideoRecipePlaybackRequest(
                    AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA,
                    VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "david"),
                ),
            )
        assertThat(videoClicks).isEqualTo(0)
        assertThat(playlistClicks).isEqualTo(0)
    }

    @Test
    fun `enabled live recipe row keeps live status and invokes recipe navigation`() {
        val entry =
            AnantPlayRecipeCatalog
                .entriesFor(
                    AnantPlayRecipeCatalog.RECIPE_RETROSTRANGE,
                    VideoRecipeInput.Browse(VideoBrowseCategory.LIVE_TV, ""),
                ).single()
        val requests = ArrayList<VideoRecipePlaybackRequest>()

        rule.setContent {
            MaterialTheme {
                VideoBrowseGroupRow(
                    group = groupVideoBrowseEntries(listOf(entry)).single(),
                    onVideoClick = {},
                    onPlaylistClick = {},
                    onRecipePlay = { requests += it },
                )
            }
        }

        rule
            .onNodeWithText(
                listOf(
                    context.getString(R.string.video_browse_availability_live),
                    context.getString(R.string.video_format_original_live),
                    context.getString(R.string.video_origin_original_provider),
                ).joinToString(" · "),
            ).assertExists()
        rule.onNodeWithText("RetroStrange TV").assertHasClickAction().performClick()
        assertThat(requests)
            .containsExactly(
                VideoRecipePlaybackRequest(
                    AnantPlayRecipeCatalog.RECIPE_RETROSTRANGE,
                    VideoRecipeInput.Live(VideoBrowseCategory.LIVE_TV, "retrostrange-tv"),
                ),
            )
    }

    @Test
    fun `disabled recipe row and metadata row never imply clickable playback`() {
        val liveRecipe = liveRecipeEntry()
        val metadata = metadataEntry()
        val requests = ArrayList<VideoRecipePlaybackRequest>()
        var videoClicks = 0
        var playlistClicks = 0

        rule.setContent {
            MaterialTheme {
                Column {
                    VideoBrowseGroupRow(
                        group = groupVideoBrowseEntries(listOf(liveRecipe)).single(),
                        onVideoClick = { videoClicks++ },
                        onPlaylistClick = { playlistClicks++ },
                    )
                    VideoBrowseGroupRow(
                        group = groupVideoBrowseEntries(listOf(metadata)).single(),
                        onVideoClick = { videoClicks++ },
                        onPlaylistClick = { playlistClicks++ },
                        onRecipePlay = { requests += it },
                    )
                }
            }
        }

        rule.onNodeWithText("RetroStrange TV").assertHasNoClickAction().performClick()
        rule.onNodeWithText("Cineverse TV channels").assertHasNoClickAction().performClick()
        rule
            .onNodeWithText(
                listOf(
                    context.getString(R.string.video_browse_availability_live),
                    context.getString(R.string.video_format_original_live),
                    context.getString(R.string.video_origin_original_provider),
                ).joinToString(" · "),
            ).assertExists()
        rule
            .onNodeWithText(context.getString(R.string.video_browse_availability_unavailable))
            .assertExists()
        assertThat(requests).isEmpty()
        assertThat(videoClicks).isEqualTo(0)
        assertThat(playlistClicks).isEqualTo(0)
    }

    private fun liveRecipeEntry(): VideoCatalogEntry =
        AnantPlayRecipeCatalog
            .entriesFor(
                AnantPlayRecipeCatalog.RECIPE_RETROSTRANGE,
                VideoRecipeInput.Browse(VideoBrowseCategory.LIVE_TV, ""),
            ).single()

    private fun metadataEntry(): VideoCatalogEntry =
        AnantPlayRecipeCatalog
            .entriesFor(
                AnantPlayRecipeCatalog.RECIPE_CINEVERSE,
                VideoRecipeInput.Browse(VideoBrowseCategory.TV_SERIES, ""),
            ).single()
}
