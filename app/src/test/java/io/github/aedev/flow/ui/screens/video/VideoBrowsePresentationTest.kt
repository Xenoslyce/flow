/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.ui.screens.video

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.video.browse.VideoBrowseCategory
import io.github.aedev.flow.data.video.browse.VideoCatalogEntry
import io.github.aedev.flow.data.video.browse.VideoCatalogIdentity
import io.github.aedev.flow.data.video.browse.VideoCatalogPlayback
import io.github.aedev.flow.data.video.browse.VideoEntryAvailability
import io.github.aedev.flow.data.video.browse.VideoEntryOrigin
import io.github.aedev.flow.data.video.browse.VideoRecipeInput
import org.junit.Test

class VideoBrowsePresentationTest {
    @Test
    fun `youtube rows keep existing navigation actions while recipe and unavailable rows stay noninteractive`() {
        val video = video("v1")
        val youtube = entry("video:v1", VideoCatalogPlayback.YouTubeVideo(video))
        assertThat(youtube.browsePlaybackAction()).isEqualTo(VideoBrowsePlaybackAction.OpenVideo(video))

        val playlist = entry("playlist:p1", VideoCatalogPlayback.YouTubePlaylist("p1"))
        assertThat(playlist.browsePlaybackAction()).isEqualTo(VideoBrowsePlaybackAction.OpenPlaylist("p1"))

        val recipe =
            entry(
                "recipe:r1",
                VideoCatalogPlayback.AnantPlayRecipeStream(
                    recipeId = "recipe",
                    input =
                        VideoRecipeInput.Browse(
                            category = VideoBrowseCategory.MOVIES,
                            query = "",
                        ),
                ),
                availability = VideoEntryAvailability.LIVE,
            )
        assertThat(recipe.availability).isEqualTo(VideoEntryAvailability.LIVE)
        assertThat(recipe.browsePlaybackAction()).isNull()

        val unavailable = entry("video:u1", VideoCatalogPlayback.Unavailable, VideoEntryAvailability.UNAVAILABLE)
        assertThat(unavailable.browsePlaybackAction()).isNull()

        val upcoming = entry("video:up1", VideoCatalogPlayback.YouTubeVideo(video), VideoEntryAvailability.UPCOMING)
        assertThat(upcoming.browsePlaybackAction()).isNull()
    }

    @Test
    fun `verified identity groups selections with first playable primary and selectable sources`() {
        val unavailable =
            entry(
                key = "metadata:unavailable",
                playback = VideoCatalogPlayback.Unavailable,
                availability = VideoEntryAvailability.UNAVAILABLE,
                origin = VideoEntryOrigin.ORIGINAL_PROVIDER,
            )
        val primary =
            entry(
                key = "video:playable",
                playback = VideoCatalogPlayback.YouTubeVideo(video("playable")),
                origin = VideoEntryOrigin.ALTERNATIVE_OFFICIAL,
            )
        val identity = VideoCatalogIdentity(workId = "verified-work")

        val group =
            groupVideoBrowseEntries(
                entries = listOf(unavailable, primary),
                verifiedIdentities = mapOf(unavailable.key to identity, primary.key to identity),
            ).single()

        assertThat(group.hasMultipleSelections).isTrue()
        assertThat(group.primary).isEqualTo(primary)
        assertThat(group.selectionFor(null)).isEqualTo(primary)
        assertThat(group.selectionFor("missing")).isEqualTo(primary)
        assertThat(group.selectionFor(unavailable.key)).isEqualTo(unavailable)
    }

    @Test
    fun `same title without verified identity stays separate and list keys stay stable`() {
        val first = entry("video:a", VideoCatalogPlayback.Unavailable)
        val second =
            entry("video:b", VideoCatalogPlayback.YouTubeVideo(video("b"))).copy(
                title = first.title,
                channelName = first.channelName,
            )

        val groups = groupVideoBrowseEntries(listOf(first, second))

        assertThat(groups.map { it.key }).containsExactly(first.key, second.key).inOrder()
        assertThat(groups.map { it.stableListKey(0) }).containsExactly(first.key, second.key).inOrder()

        val unkeyed = entry("", VideoCatalogPlayback.Unavailable)
        assertThat(groupVideoBrowseEntries(listOf(unkeyed)).single().stableListKey(3))
            .isEqualTo("unkeyed:3:")
    }

    private fun entry(
        key: String,
        playback: VideoCatalogPlayback,
        availability: VideoEntryAvailability = VideoEntryAvailability.PLAYABLE,
        origin: VideoEntryOrigin = VideoEntryOrigin.GENERIC,
    ): VideoCatalogEntry =
        VideoCatalogEntry(
            key = key,
            thumbnailId = "t",
            title = "Shared title",
            channelName = "Channel",
            thumbnailUrl = "",
            durationSeconds = 60,
            availability = availability,
            playback = playback,
            origin = origin,
        )

    private fun video(id: String): Video =
        Video(
            id = id,
            title = "Title $id",
            channelName = "Channel",
            channelId = "c1",
            thumbnailUrl = "",
            duration = 60,
            viewCount = 0,
            uploadDate = "",
        )
}
