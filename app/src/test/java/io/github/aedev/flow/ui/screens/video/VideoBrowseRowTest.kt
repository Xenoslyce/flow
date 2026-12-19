/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import android.app.Application
import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.R
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.VideoCatalogEntry
import io.github.aedev.flow.data.video.browse.VideoCatalogGrouping
import io.github.aedev.flow.data.video.browse.VideoCatalogIdentity
import io.github.aedev.flow.data.video.browse.VideoCatalogPlayback
import io.github.aedev.flow.data.video.browse.VideoEntryAvailability
import io.github.aedev.flow.data.video.browse.VideoEntryFormat
import io.github.aedev.flow.data.video.browse.VideoEntryOrigin
import io.github.aedev.flow.data.video.browse.VideoRecipeInput
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp")
class VideoBrowseRowTest {
    @get:Rule
    val rule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `primary playable selection is clickable and a source chip can select a disabled selection`() {
        val video =
            Video(
                id = "playable",
                title = "Official replay",
                channelName = "Official channel",
                channelId = "c1",
                thumbnailUrl = "",
                duration = 120,
                viewCount = 0,
                uploadDate = "",
            )
        val unavailable =
            VideoCatalogEntry(
                key = "metadata:unavailable",
                thumbnailId = "unavailable",
                title = "Metadata selection",
                channelName = "Original channel",
                thumbnailUrl = "",
                durationSeconds = 0,
                availability = VideoEntryAvailability.UNAVAILABLE,
                playback = VideoCatalogPlayback.Unavailable,
                origin = VideoEntryOrigin.ORIGINAL_PROVIDER,
                format = VideoEntryFormat.METADATA_ONLY,
            )
        val playable =
            VideoCatalogEntry(
                key = "video:playable",
                thumbnailId = "playable",
                title = "Playable selection",
                channelName = "Official channel",
                thumbnailUrl = "",
                durationSeconds = 120,
                availability = VideoEntryAvailability.PLAYABLE,
                playback = VideoCatalogPlayback.YouTubeVideo(video),
                origin = VideoEntryOrigin.ALTERNATIVE_OFFICIAL,
                format = VideoEntryFormat.OFFICIAL_REPLAY,
            )
        val identity = VideoCatalogIdentity(workId = "work-row")
        val group =
            VideoCatalogGrouping
                .group(
                    entries = listOf(unavailable, playable),
                    identities = mapOf(unavailable.key to identity, playable.key to identity),
                ).single()
        val opened = ArrayList<Video>()

        rule.setContent {
            MaterialTheme {
                VideoBrowseGroupRow(
                    group = group,
                    onVideoClick = { opened += it },
                    onPlaylistClick = {},
                )
            }
        }

        rule.onNodeWithText("Playable selection").assertExists()
        rule.onNodeWithText("Playable selection").performClick()
        assertThat(opened).containsExactly(video)

        val unavailableChip =
            listOf(
                "Original channel",
                unavailable.origin.labelText(),
                unavailable.availability.labelText(),
                unavailable.format.labelText(),
            ).joinToString(" · ")
        rule.onNodeWithText(unavailableChip).performClick()
        rule.onNodeWithText("Metadata selection").assertExists()
        rule.onNodeWithText("Metadata selection").assertHasNoClickAction()
        assertThat(opened).containsExactly(video)
    }

    @Test
    fun `recipe stream row shows live availability but does not invoke navigation`() {
        val recipe =
            VideoCatalogEntry(
                key = "recipe:live",
                thumbnailId = "live",
                title = "Live recipe channel",
                channelName = "Original live",
                thumbnailUrl = "",
                durationSeconds = 0,
                availability = VideoEntryAvailability.LIVE,
                playback =
                    VideoCatalogPlayback.AnantPlayRecipeStream(
                        recipeId = "recipe",
                        input =
                            VideoRecipeInput.Live(
                                category = VideoBrowseCategory.LIVE_TV,
                                eventId = "live",
                            ),
                    ),
                origin = VideoEntryOrigin.ORIGINAL_PROVIDER,
                format = VideoEntryFormat.ORIGINAL_LIVE,
            )
        val group = VideoCatalogGrouping.group(listOf(recipe)).single()
        var opened = false

        rule.setContent {
            MaterialTheme {
                VideoBrowseGroupRow(
                    group = group,
                    onVideoClick = { opened = true },
                    onPlaylistClick = { opened = true },
                )
            }
        }

        rule.onNodeWithText("Live recipe channel").assertHasNoClickAction()
        rule
            .onNodeWithText(
                listOf(
                    context.getString(R.string.video_browse_availability_live),
                    context.getString(R.string.video_format_original_live),
                    context.getString(R.string.video_origin_original_provider),
                ).joinToString(" · "),
            ).assertExists()
        rule.onNodeWithText("Live recipe channel").performClick()
        assertThat(opened).isFalse()
    }

    private fun VideoEntryOrigin.labelText(): String =
        when (this) {
            VideoEntryOrigin.GENERIC -> ""
            VideoEntryOrigin.ORIGINAL_PROVIDER -> context.getString(R.string.video_origin_original_provider)
            VideoEntryOrigin.ALTERNATIVE_OFFICIAL -> context.getString(R.string.video_origin_alternative_official)
        }

    private fun VideoEntryAvailability.labelText(): String =
        when (this) {
            VideoEntryAvailability.PLAYABLE -> context.getString(R.string.video_browse_availability_playable)
            VideoEntryAvailability.LIVE -> context.getString(R.string.video_browse_availability_live)
            VideoEntryAvailability.UPCOMING -> context.getString(R.string.video_browse_availability_upcoming)
            VideoEntryAvailability.PLAYLIST -> context.getString(R.string.video_browse_availability_playlist)
            VideoEntryAvailability.UNAVAILABLE -> context.getString(R.string.video_browse_availability_unavailable)
        }

    private fun VideoEntryFormat.labelText(): String =
        when (this) {
            VideoEntryFormat.STANDARD -> ""
            VideoEntryFormat.OFFICIAL_FULL_EPISODE -> context.getString(R.string.video_format_official_full_episode)
            VideoEntryFormat.OFFICIAL_FILM -> context.getString(R.string.video_format_official_film)
            VideoEntryFormat.OFFICIAL_REPLAY -> context.getString(R.string.video_format_official_replay)
            VideoEntryFormat.OFFICIAL_LIVE -> context.getString(R.string.video_format_official_live)
            VideoEntryFormat.ORIGINAL_VOD -> context.getString(R.string.video_format_original_vod)
            VideoEntryFormat.ORIGINAL_REPLAY -> context.getString(R.string.video_format_original_replay)
            VideoEntryFormat.ORIGINAL_LIVE -> context.getString(R.string.video_format_original_live)
            VideoEntryFormat.SHORT_FILM -> context.getString(R.string.video_format_short_film)
            VideoEntryFormat.SHORT_CLIP -> context.getString(R.string.video_format_short_clip)
            VideoEntryFormat.METADATA_ONLY -> context.getString(R.string.video_format_metadata_only)
        }
}
