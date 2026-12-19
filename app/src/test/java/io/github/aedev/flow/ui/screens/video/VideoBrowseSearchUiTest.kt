/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import android.app.Application
import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.R
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.video.browse.MediaCatalogEntryMetadata
import io.github.aedev.flow.data.video.browse.MediaCatalogItem
import io.github.aedev.flow.data.video.browse.MediaCatalogMetadata
import io.github.aedev.flow.data.video.browse.MediaCatalogSearch
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.VideoCatalogEntry
import io.github.aedev.flow.data.video.browse.VideoCatalogIdentity
import io.github.aedev.flow.data.video.browse.VideoCatalogPlayback
import io.github.aedev.flow.data.video.browse.VideoEntryAvailability
import io.github.aedev.flow.data.video.browse.VideoEntryFormat
import io.github.aedev.flow.data.video.browse.VideoEntryOrigin
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w1000dp-h891dp")
class VideoBrowseSearchUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `media section is named Media`() {
        assertThat(context.getString(R.string.video_browse_title)).isEqualTo("Media")
    }

    @Test
    fun `search field clear control empties the query`() {
        var query by mutableStateOf("gundam")
        rule.setContent {
            MaterialTheme {
                VideoBrowseSearchField(
                    query = query,
                    onQueryChange = { query = it },
                    onClear = { query = "" },
                )
            }
        }

        rule.onNodeWithContentDescription(context.getString(R.string.clear)).performClick()
        rule.waitForIdle()

        assertThat(query).isEmpty()
    }

    @Test
    fun `empty search results show the no results state`() {
        rule.setContent {
            MaterialTheme {
                VideoBrowseSearchBody(
                    results = emptyList(),
                    onVideoClick = {},
                    onPlaylistClick = {},
                    onRecipePlay = null,
                )
            }
        }

        rule.onNodeWithText(context.getString(R.string.video_browse_search_no_results_title)).assertExists()
        rule.onNodeWithText(context.getString(R.string.video_browse_search_no_results_subtitle)).assertExists()
    }

    @Test
    fun `search results reuse grouped rows and source chip selection`() {
        val video =
            Video(
                id = "playable",
                title = "Playable selection",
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
        val identity = VideoCatalogIdentity(workId = "work-search")
        val metadata =
            MediaCatalogMetadata(
                entries =
                    mapOf(
                        unavailable.key to MediaCatalogEntryMetadata(identity = identity),
                        playable.key to MediaCatalogEntryMetadata(identity = identity),
                    ),
            )
        val results =
            MediaCatalogSearch
                .index(
                    items =
                        listOf(
                            MediaCatalogItem(VideoBrowseCategory.MOVIES, unavailable),
                            MediaCatalogItem(VideoBrowseCategory.MOVIES, playable),
                        ),
                    metadata = metadata,
                ).search("selection")
        assertThat(results).hasSize(1)
        val opened = ArrayList<Video>()

        rule.setContent {
            MaterialTheme {
                VideoBrowseSearchBody(
                    results = results,
                    onVideoClick = { opened += it },
                    onPlaylistClick = {},
                    onRecipePlay = null,
                )
            }
        }

        rule.onNodeWithText("Playable selection").performClick()
        assertThat(opened).containsExactly(video)

        val unavailableChip =
            listOf(
                "Original channel",
                context.getString(R.string.video_origin_original_provider),
                context.getString(R.string.video_browse_availability_unavailable),
                context.getString(R.string.video_format_metadata_only),
            ).joinToString(" · ")
        rule.onNodeWithText(unavailableChip).performClick()
        rule.onNodeWithText("Metadata selection").assertExists().assertHasNoClickAction()
        assertThat(opened).containsExactly(video)
    }

    @Test
    fun `search filter lists all five categories and reports all or one category`() {
        val selected = mutableListOf<VideoBrowseCategory?>()
        rule.setContent {
            MaterialTheme {
                VideoBrowseSearchFilterBar(
                    selected = null,
                    onSelect = { selected += it },
                )
            }
        }

        rule
            .onNodeWithText(context.getString(R.string.video_browse_search_all_categories))
            .performClick()
        for (category in VideoBrowseCategory.entries) {
            rule.onNodeWithText(context.getString(category.labelRes())).assertExists()
        }
        rule
            .onNodeWithText(context.getString(VideoBrowseCategory.ANIME.labelRes()))
            .performClick()

        assertThat(selected).containsExactly(null, VideoBrowseCategory.ANIME).inOrder()
    }
}
