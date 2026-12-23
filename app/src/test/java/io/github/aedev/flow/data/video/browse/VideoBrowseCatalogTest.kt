/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.ContentType
import io.github.aedev.flow.data.local.SearchFilter
import io.github.aedev.flow.data.model.Channel
import io.github.aedev.flow.data.model.Playlist
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.paging.toSearchParams
import io.github.aedev.flow.data.repository.YouTubeRepository
import io.github.aedev.flow.innertube.YouTube
import io.github.aedev.flow.innertube.pages.explore.ExploreDestination
import io.github.aedev.flow.innertube.pages.explore.ExploreDestinationPage
import io.github.aedev.flow.innertube.pages.renderer.FeedItem
import io.github.aedev.flow.innertube.pages.renderer.FeedShelf
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test

class VideoBrowseCatalogTest {
    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `the five categories map onto existing inputs only`() {
        val movies = VideoBrowseCatalog.inputFor(VideoBrowseCategory.MOVIES) as VideoProviderInput.Search
        assertThat(movies.query).isEqualTo("movies")
        assertThat(movies.filter.contentType).isEqualTo(ContentType.MOVIES)
        assertThat(movies.filter.toSearchParams()).isNotNull()

        val anime = VideoBrowseCatalog.inputFor(VideoBrowseCategory.ANIME) as VideoProviderInput.Search
        assertThat(anime.filter).isEqualTo(SearchFilter(contentType = ContentType.VIDEOS))

        val tv = VideoBrowseCatalog.inputFor(VideoBrowseCategory.TV_SERIES) as VideoProviderInput.Search
        assertThat(tv.filter).isEqualTo(SearchFilter(contentType = ContentType.VIDEOS))

        assertThat(VideoBrowseCatalog.inputFor(VideoBrowseCategory.LIVE_TV))
            .isEqualTo(VideoProviderInput.Explore(ExploreDestination.LIVE))
        assertThat(VideoBrowseCatalog.inputFor(VideoBrowseCategory.SPORTS))
            .isEqualTo(VideoProviderInput.Explore(ExploreDestination.SPORTS))
    }

    @Test
    fun `availability follows real media flags rather than category labels`() {
        val regular = video("v1")
        assertThat(VideoBrowseCatalog.videoEntry(regular).availability).isEqualTo(VideoEntryAvailability.PLAYABLE)
        assertThat(VideoBrowseCatalog.videoEntry(regular).playback)
            .isEqualTo(VideoCatalogPlayback.YouTubeVideo(regular))

        val live = video("v2", isLive = true)
        assertThat(VideoBrowseCatalog.videoEntry(live).availability).isEqualTo(VideoEntryAvailability.LIVE)
        assertThat(VideoBrowseCatalog.videoEntry(live).playback)
            .isEqualTo(VideoCatalogPlayback.YouTubeVideo(live))

        val upcoming = video("v3", isUpcoming = true)
        assertThat(VideoBrowseCatalog.videoEntry(upcoming).availability).isEqualTo(VideoEntryAvailability.UPCOMING)
        assertThat(VideoBrowseCatalog.videoEntry(upcoming).playback).isEqualTo(VideoCatalogPlayback.Unavailable)

        val catalogOnly = video("v4", isCatalogOnly = true)
        assertThat(VideoBrowseCatalog.videoEntry(catalogOnly).availability).isEqualTo(VideoEntryAvailability.UNAVAILABLE)
        assertThat(VideoBrowseCatalog.videoEntry(catalogOnly).playback).isEqualTo(VideoCatalogPlayback.Unavailable)
    }

    @Test
    fun `explore shelves keep playable videos and playlists and drop non-media items`() {
        val videoItem = FeedItem.VideoItem(video("v1"))
        val duplicate = FeedItem.VideoItem(video("v1"))
        val playlist = Playlist(id = "p1", name = "Films", thumbnailUrl = "", videoCount = 3)
        val playlists = FeedItem.PlaylistItem(playlist)
        val channel = FeedItem.RelatedChannelItem(Channel("c1", "Channel", "", 0))
        val page =
            ExploreDestinationPage(
                shelves =
                    listOf(
                        FeedShelf(id = "s1", items = listOf(videoItem, duplicate, playlists, channel)),
                    ),
            )

        val entries = VideoBrowseCatalog.entriesFor(page)

        assertThat(entries.map(VideoCatalogEntry::key)).containsExactly("video:v1", "playlist:p1").inOrder()
        assertThat(entries.last().availability).isEqualTo(VideoEntryAvailability.PLAYLIST)
        assertThat(entries.last().playback).isEqualTo(VideoCatalogPlayback.YouTubePlaylist("p1"))
    }

    @Test
    fun `the youtube provider maps search and explore results and leaves the recipe provider unsupported`() =
        runBlocking {
            val repository = mockk<YouTubeRepository>()
            val video = video("v1")
            coEvery { repository.searchVideoPage(any(), any(), any()) } returns Result.success(listOf(video) to null)
            mockkObject(YouTube)
            every { YouTube.exploreDestination(any(), any()) } returns
                flowOf(
                    ExploreDestinationPage(
                        shelves = listOf(FeedShelf(id = "s1", items = listOf(FeedItem.VideoItem(video)))),
                    ),
                )
            val provider = YouTubeVideoCatalogProvider(repository)

            val search = provider.load(VideoBrowseCatalog.inputFor(VideoBrowseCategory.MOVIES))
            assertThat(search).isInstanceOf(ProviderCatalogPage.Loaded::class.java)
            val loadedSearch = search as ProviderCatalogPage.Loaded
            assertThat(loadedSearch.source).isEqualTo(VideoCatalogSource.YOUTUBE_SEARCH)
            assertThat(loadedSearch.entries.map(VideoCatalogEntry::key)).containsExactly("video:v1")

            val explore = provider.load(VideoBrowseCatalog.inputFor(VideoBrowseCategory.LIVE_TV))
            val loadedExplore = explore as ProviderCatalogPage.Loaded
            assertThat(loadedExplore.source).isEqualTo(VideoCatalogSource.YOUTUBE_EXPLORE)
            assertThat(loadedExplore.entries.map(VideoCatalogEntry::key)).containsExactly("video:v1")

            val recipe =
                provider.load(
                    VideoProviderInput.AnantPlayRecipe(
                        recipeId = "recipe-1",
                        input = VideoRecipeInput.Browse(VideoBrowseCategory.MOVIES, "movies"),
                    ),
                )
            assertThat(recipe)
                .isEqualTo(ProviderCatalogPage.Unsupported(VideoProviderUnavailable.PROVIDER_NOT_CONFIGURED))
        }

    private fun video(
        id: String,
        isLive: Boolean = false,
        isUpcoming: Boolean = false,
        isCatalogOnly: Boolean = false,
    ): Video =
        Video(
            id = id,
            title = "Title $id",
            channelName = "Channel",
            channelId = "c1",
            thumbnailUrl = "",
            duration = 120,
            viewCount = 0,
            uploadDate = "",
            isLive = isLive,
            isUpcoming = isUpcoming,
            isCatalogOnly = isCatalogOnly,
        )
}
