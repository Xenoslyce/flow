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
import io.github.aedev.flow.data.video.browse.VideoCatalogPlayback
import io.github.aedev.flow.data.video.browse.VideoEntryAvailability
import io.github.aedev.flow.data.video.browse.VideoEntryFormat
import io.github.aedev.flow.data.video.browse.VideoEntryOrigin
import io.github.aedev.flow.data.video.browse.VideoRecipeInput
import org.junit.Test

class VideoBrowseAvailabilityTest {
    @Test
    fun `disabled direct streams report unavailable instead of playable or live`() {
        val input =
            VideoRecipeInput.Live(
                category = VideoBrowseCategory.LIVE_TV,
                eventId = "live",
            )
        val live =
            entry(
                playback = VideoCatalogPlayback.AnantPlayRecipeStream("recipe", input),
                availability = VideoEntryAvailability.LIVE,
                format = VideoEntryFormat.ORIGINAL_LIVE,
            )
        val playable =
            entry(
                playback = VideoCatalogPlayback.AnantPlayRecipeStream("recipe", input),
                availability = VideoEntryAvailability.PLAYABLE,
                format = VideoEntryFormat.ORIGINAL_VOD,
            )

        assertThat(live.visibleAvailability()).isEqualTo(VideoEntryAvailability.UNAVAILABLE)
        assertThat(playable.visibleAvailability()).isEqualTo(VideoEntryAvailability.UNAVAILABLE)
        assertThat(live.browsePlaybackAction()).isNull()
        assertThat(playable.browsePlaybackAction()).isNull()
        assertThat(live.format).isEqualTo(VideoEntryFormat.ORIGINAL_LIVE)
        assertThat(playable.format).isEqualTo(VideoEntryFormat.ORIGINAL_VOD)
    }

    @Test
    fun `eligible playback keeps its reported status`() {
        val video = video("v1")
        val playable =
            entry(
                playback = VideoCatalogPlayback.YouTubeVideo(video),
                availability = VideoEntryAvailability.PLAYABLE,
            )
        val live =
            entry(
                playback = VideoCatalogPlayback.YouTubeVideo(video),
                availability = VideoEntryAvailability.LIVE,
            )
        val playlist =
            entry(
                playback = VideoCatalogPlayback.YouTubePlaylist("p1"),
                availability = VideoEntryAvailability.PLAYLIST,
            )

        assertThat(playable.visibleAvailability()).isEqualTo(VideoEntryAvailability.PLAYABLE)
        assertThat(live.visibleAvailability()).isEqualTo(VideoEntryAvailability.LIVE)
        assertThat(playlist.visibleAvailability()).isEqualTo(VideoEntryAvailability.PLAYLIST)
        assertThat(playable.browsePlaybackAction()).isEqualTo(VideoBrowsePlaybackAction.OpenVideo(video))
        assertThat(playlist.browsePlaybackAction()).isEqualTo(VideoBrowsePlaybackAction.OpenPlaylist("p1"))
    }

    @Test
    fun `upcoming and unavailable metadata keep their honest status`() {
        val video = video("upcoming")
        val upcoming =
            entry(
                playback = VideoCatalogPlayback.YouTubeVideo(video),
                availability = VideoEntryAvailability.UPCOMING,
                format = VideoEntryFormat.METADATA_ONLY,
                origin = VideoEntryOrigin.ORIGINAL_PROVIDER,
            )
        val metadata =
            entry(
                playback = VideoCatalogPlayback.Unavailable,
                availability = VideoEntryAvailability.UNAVAILABLE,
                format = VideoEntryFormat.METADATA_ONLY,
                origin = VideoEntryOrigin.ORIGINAL_PROVIDER,
            )

        assertThat(upcoming.visibleAvailability()).isEqualTo(VideoEntryAvailability.UPCOMING)
        assertThat(metadata.visibleAvailability()).isEqualTo(VideoEntryAvailability.UNAVAILABLE)
        assertThat(upcoming.browsePlaybackAction()).isNull()
        assertThat(metadata.browsePlaybackAction()).isNull()
        assertThat(metadata.format).isEqualTo(VideoEntryFormat.METADATA_ONLY)
        assertThat(metadata.origin).isEqualTo(VideoEntryOrigin.ORIGINAL_PROVIDER)
    }

    private fun entry(
        playback: VideoCatalogPlayback,
        availability: VideoEntryAvailability,
        format: VideoEntryFormat = VideoEntryFormat.STANDARD,
        origin: VideoEntryOrigin = VideoEntryOrigin.GENERIC,
    ): VideoCatalogEntry =
        VideoCatalogEntry(
            key = "entry",
            thumbnailId = "thumb",
            title = "Title",
            channelName = "Channel",
            thumbnailUrl = "",
            durationSeconds = 60,
            availability = availability,
            playback = playback,
            origin = origin,
            format = format,
        )

    private fun video(id: String): Video =
        Video(
            id = id,
            title = "Title $id",
            channelName = "Channel",
            channelId = "channel",
            thumbnailUrl = "",
            duration = 60,
            viewCount = 0,
            uploadDate = "",
        )
}
