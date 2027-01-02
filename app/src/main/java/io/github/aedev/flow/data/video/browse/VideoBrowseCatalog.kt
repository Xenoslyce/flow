/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import io.github.aedev.flow.data.local.ContentType
import io.github.aedev.flow.data.local.Duration
import io.github.aedev.flow.data.local.SearchFilter
import io.github.aedev.flow.data.model.Playlist
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.innertube.pages.explore.ExploreDestination
import io.github.aedev.flow.innertube.pages.explore.ExploreDestinationPage
import io.github.aedev.flow.innertube.pages.renderer.FeedItem

/** Maps the five categories onto existing catalog inputs and sanitizes their output for the UI. */
object VideoBrowseCatalog {
    fun inputFor(category: VideoBrowseCategory): VideoProviderInput =
        when (category) {
            VideoBrowseCategory.MOVIES -> {
                VideoProviderInput.Search(
                    query = "movies",
                    filter = SearchFilter(contentType = ContentType.MOVIES),
                )
            }

            // Fork (Jan 2, Milestone 2 B1): episodes, not clips and fan edits. A search for the bare word filled Anime with
            // AMVs and TV with trailers; only videos over 20 minutes, asked for as full episodes, come back now.
            VideoBrowseCategory.ANIME -> {
                VideoProviderInput.Search(
                    query = "anime full episode official",
                    filter = SearchFilter(contentType = ContentType.VIDEOS, duration = Duration.OVER_20_MINUTES),
                )
            }

            VideoBrowseCategory.TV_SERIES -> {
                VideoProviderInput.Search(
                    query = "tv series full episode",
                    filter = SearchFilter(contentType = ContentType.VIDEOS, duration = Duration.OVER_20_MINUTES),
                )
            }

            VideoBrowseCategory.LIVE_TV -> {
                VideoProviderInput.Explore(ExploreDestination.LIVE)
            }

            VideoBrowseCategory.SPORTS -> {
                VideoProviderInput.Explore(ExploreDestination.SPORTS)
            }
        }

    fun categoryFor(input: VideoProviderInput): VideoBrowseCategory? =
        when (input) {
            is VideoProviderInput.Search, is VideoProviderInput.Explore -> {
                VideoBrowseCategory.entries.firstOrNull { inputFor(it) == input }
            }

            is VideoProviderInput.AnantPlayRecipe -> {
                input.input.category
            }
        }

    fun videoEntry(video: Video): VideoCatalogEntry {
        val availability =
            when {
                !video.isPlayable -> VideoEntryAvailability.UNAVAILABLE
                video.isUpcoming -> VideoEntryAvailability.UPCOMING
                video.isLive -> VideoEntryAvailability.LIVE
                else -> VideoEntryAvailability.PLAYABLE
            }
        val playback =
            when (availability) {
                VideoEntryAvailability.PLAYABLE, VideoEntryAvailability.LIVE -> {
                    VideoCatalogPlayback.YouTubeVideo(video)
                }

                else -> {
                    VideoCatalogPlayback.Unavailable
                }
            }
        return VideoCatalogEntry(
            key = "video:${video.id}",
            thumbnailId = video.id,
            title = video.title,
            channelName = video.channelName,
            thumbnailUrl = video.thumbnailUrl,
            durationSeconds = video.duration,
            availability = availability,
            playback = playback,
        )
    }

    fun playlistEntry(playlist: Playlist): VideoCatalogEntry =
        VideoCatalogEntry(
            key = "playlist:${playlist.id}",
            thumbnailId = playlist.id,
            title = playlist.name,
            channelName = "",
            thumbnailUrl = playlist.thumbnailUrl,
            durationSeconds = 0,
            availability = VideoEntryAvailability.PLAYLIST,
            playback = VideoCatalogPlayback.YouTubePlaylist(playlist.id),
        )

    fun feedEntry(item: FeedItem): VideoCatalogEntry? =
        when (item) {
            is FeedItem.VideoItem -> videoEntry(item.video)
            is FeedItem.ShortItem -> videoEntry(item.video)
            is FeedItem.PlaylistItem -> playlistEntry(item.playlist)
            is FeedItem.RelatedChannelItem, is FeedItem.PostItem -> null
        }

    fun entriesFor(page: ExploreDestinationPage): List<VideoCatalogEntry> =
        page.shelves
            .asSequence()
            .flatMap { shelf -> shelf.items.asSequence() }
            .mapNotNull(::feedEntry)
            .distinctBy(VideoCatalogEntry::key)
            .toList()
}
