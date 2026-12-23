/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.ContentType
import io.github.aedev.flow.data.local.SearchFilter
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.repository.YouTubeRepository
import io.github.aedev.flow.utils.LoadErrorKind
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.IOException

class AnantPlayRecipeCatalogTest {
    @Test
    fun `each category exposes named original picks before official alternatives`() {
        val movies = browse(VideoBrowseCategory.MOVIES)
        assertThat(movies.map(VideoCatalogEntry::key))
            .containsExactly(
                "3e9f606713ef:david",
                "855557094dd4:3m50u3f",
                "video:YYqJMKhaLhk",
            ).inOrder()
        assertThat(movies.map(VideoCatalogEntry::origin))
            .containsExactly(
                VideoEntryOrigin.ORIGINAL_PROVIDER,
                VideoEntryOrigin.ORIGINAL_PROVIDER,
                VideoEntryOrigin.ALTERNATIVE_OFFICIAL,
            ).inOrder()
        assertThat(movies.map(VideoCatalogEntry::format))
            .containsExactly(
                VideoEntryFormat.SHORT_FILM,
                VideoEntryFormat.SHORT_CLIP,
                VideoEntryFormat.OFFICIAL_FILM,
            ).inOrder()
        assertThat(movies.first().playback)
            .isEqualTo(
                VideoCatalogPlayback.AnantPlayRecipeStream(
                    recipeId = AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA,
                    input = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "david"),
                ),
            )
        assertThat(movies.last().playback).isInstanceOf(VideoCatalogPlayback.YouTubeVideo::class.java)
        assertThat(movies.last().note).isEqualTo(VideoEntryNote.CAMPAIGN_LIMITED)

        val anime = browse(VideoBrowseCategory.ANIME)
        assertThat(anime.map(VideoCatalogEntry::key))
            .containsExactly(
                "video:14jIoizA--c",
                "video:0xbdkTQdhOQ",
                "video:rhOIwmWvWMo",
                "video:7jLv_j-m8F4",
            ).inOrder()
        assertThat(anime.all { it.origin == VideoEntryOrigin.ALTERNATIVE_OFFICIAL }).isTrue()
        assertThat(anime.all { it.format == VideoEntryFormat.OFFICIAL_FULL_EPISODE }).isTrue()

        val tv = browse(VideoBrowseCategory.TV_SERIES)
        assertThat(tv.map(VideoCatalogEntry::key))
            .containsExactly(
                "486b11526a74:red-bull-setlist-2026-chicago-feat-lil-yachty",
                "486b11526a74:planet-zebulon-mixtape",
                "a395b2f1b1ed:cineverse-tv",
                "video:oh5p5f5_-7A",
                "video:6iSNRU7Yi_M",
                "video:z3koLEOk1Nk",
                "video:ZsxSKwrgH3w",
            ).inOrder()
        val cineverse = tv.single { it.key == "a395b2f1b1ed:cineverse-tv" }
        assertThat(cineverse.availability).isEqualTo(VideoEntryAvailability.UNAVAILABLE)
        assertThat(cineverse.playback).isEqualTo(VideoCatalogPlayback.Unavailable)
        assertThat(cineverse.format).isEqualTo(VideoEntryFormat.METADATA_ONLY)

        val live = browse(VideoBrowseCategory.LIVE_TV)
        assertThat(live.map(VideoCatalogEntry::key))
            .containsExactly(
                "831624d77be4:retrostrange-tv",
                "video:LuKwFajn37U",
                "video:gCNeDWCI0vo",
            ).inOrder()
        val retro = live.first()
        assertThat(retro.availability).isEqualTo(VideoEntryAvailability.LIVE)
        assertThat(retro.format).isEqualTo(VideoEntryFormat.ORIGINAL_LIVE)
        assertThat(retro.playback)
            .isEqualTo(
                VideoCatalogPlayback.AnantPlayRecipeStream(
                    recipeId = AnantPlayRecipeCatalog.RECIPE_RETROSTRANGE,
                    input = VideoRecipeInput.Live(VideoBrowseCategory.LIVE_TV, "retrostrange-tv"),
                ),
            )
        assertThat(live.drop(1).all { it.note == VideoEntryNote.DYNAMIC_LIVE_ID }).isTrue()

        val sports = browse(VideoBrowseCategory.SPORTS)
        assertThat(sports.map(VideoCatalogEntry::key))
            .containsExactly(
                "486b11526a74:red-bull-bc-one-world-final-2026-toronto",
                "video:uJs693eNfuQ",
                "video:uR0X43OHe7Y",
            ).inOrder()
        assertThat(sports.first().format).isEqualTo(VideoEntryFormat.ORIGINAL_REPLAY)
        assertThat(sports.first().availability).isEqualTo(VideoEntryAvailability.PLAYABLE)
    }

    @Test
    fun `recipe provider serves typed title and live inputs only`(): Unit =
        runBlocking {
            val provider = AnantPlayVideoCatalogProvider()
            val title =
                provider.load(
                    VideoProviderInput.AnantPlayRecipe(
                        recipeId = AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA,
                        input = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "david"),
                    ),
                ) as ProviderCatalogPage.Loaded
            assertThat(title.source).isEqualTo(VideoCatalogSource.ANANTPLAY_RECIPE)
            assertThat(title.entries.map(VideoCatalogEntry::key)).containsExactly("3e9f606713ef:david")

            val live =
                provider.load(
                    VideoProviderInput.AnantPlayRecipe(
                        recipeId = AnantPlayRecipeCatalog.RECIPE_RETROSTRANGE,
                        input = VideoRecipeInput.Live(VideoBrowseCategory.LIVE_TV, "retrostrange-tv"),
                    ),
                ) as ProviderCatalogPage.Loaded
            assertThat(live.entries.map(VideoCatalogEntry::title)).containsExactly("RetroStrange TV")

            assertThat(
                provider.load(
                    VideoProviderInput.AnantPlayRecipe(
                        recipeId = AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                        input = VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "david"),
                    ),
                ),
            ).isEqualTo(ProviderCatalogPage.Unsupported(VideoProviderUnavailable.PROVIDER_NOT_CONFIGURED))
            assertThat(
                provider.load(VideoBrowseCatalog.inputFor(VideoBrowseCategory.MOVIES)),
            ).isEqualTo(ProviderCatalogPage.Unsupported(VideoProviderUnavailable.PROVIDER_NOT_CONFIGURED))
        }

    @Test
    fun `combined provider prepends picks and deduplicates official videos`(): Unit =
        runBlocking {
            val youTube = mockk<YouTubeVideoCatalogProvider>()
            val genericOfficial = VideoBrowseCatalog.videoEntry(youtubeVideo("YYqJMKhaLhk"))
            val genericOther = VideoBrowseCatalog.videoEntry(youtubeVideo("generic-1"))
            coEvery { youTube.load(any()) } returns
                ProviderCatalogPage.Loaded(
                    source = VideoCatalogSource.YOUTUBE_SEARCH,
                    entries = listOf(genericOfficial, genericOther),
                )
            val provider = CombinedVideoCatalogProvider(youTube, AnantPlayVideoCatalogProvider())
            val input = VideoBrowseCatalog.inputFor(VideoBrowseCategory.MOVIES)

            val page = provider.load(input) as ProviderCatalogPage.Loaded

            assertThat(page.source).isEqualTo(VideoCatalogSource.YOUTUBE_SEARCH)
            assertThat(page.genericFailure).isNull()
            assertThat(page.entries.map(VideoCatalogEntry::key))
                .containsExactly(
                    "3e9f606713ef:david",
                    "855557094dd4:3m50u3f",
                    "video:YYqJMKhaLhk",
                    "video:generic-1",
                ).inOrder()
            coVerify(exactly = 1) { youTube.load(input) }
        }

    @Test
    fun `combined provider keeps picks visible when generic search fails`(): Unit =
        runBlocking {
            val youTube = mockk<YouTubeVideoCatalogProvider>()
            coEvery { youTube.load(any()) } throws IOException("offline")
            val provider = CombinedVideoCatalogProvider(youTube, AnantPlayVideoCatalogProvider())
            val input = VideoBrowseCatalog.inputFor(VideoBrowseCategory.MOVIES)

            val page = provider.load(input) as ProviderCatalogPage.Loaded

            assertThat(page.source).isEqualTo(VideoCatalogSource.ANANTPLAY_RECIPE)
            assertThat(page.genericFailure).isEqualTo(LoadErrorKind.OTHER)
            assertThat(page.entries.map(VideoCatalogEntry::key))
                .containsExactly(
                    "3e9f606713ef:david",
                    "855557094dd4:3m50u3f",
                    "video:YYqJMKhaLhk",
                ).inOrder()
        }

    @Test
    fun `combined provider rethrows generic failure when a category has no picks`(): Unit =
        runBlocking {
            val youTube = mockk<YouTubeVideoCatalogProvider>()
            coEvery { youTube.load(any()) } throws IOException("offline")
            val provider = CombinedVideoCatalogProvider(youTube, AnantPlayVideoCatalogProvider())
            val input =
                VideoProviderInput.Search(
                    query = "unrelated",
                    filter = SearchFilter(contentType = ContentType.VIDEOS),
                )

            val outcome = runCatching { provider.load(input) }

            assertThat(outcome.isFailure).isTrue()
        }

    @Test
    fun `combined provider delegates recipe inputs directly`(): Unit =
        runBlocking {
            val youTube = mockk<YouTubeVideoCatalogProvider>()
            coEvery { youTube.load(any()) } throws AssertionError("recipe input must not reach YouTube")
            val provider = CombinedVideoCatalogProvider(youTube, AnantPlayVideoCatalogProvider())
            val input =
                VideoProviderInput.AnantPlayRecipe(
                    recipeId = AnantPlayRecipeCatalog.RECIPE_CINEVERSE,
                    input = VideoRecipeInput.Browse(VideoBrowseCategory.TV_SERIES, ""),
                )

            val page = provider.load(input) as ProviderCatalogPage.Loaded

            assertThat(page.source).isEqualTo(VideoCatalogSource.ANANTPLAY_RECIPE)
            assertThat(page.entries.map(VideoCatalogEntry::key)).containsExactly("a395b2f1b1ed:cineverse-tv")
        }

    private fun browse(category: VideoBrowseCategory): List<VideoCatalogEntry> =
        AnantPlayRecipeCatalog
            .recipeIdsFor(category)
            .flatMap { recipeId ->
                AnantPlayRecipeCatalog.entriesFor(
                    recipeId = recipeId,
                    input = VideoRecipeInput.Browse(category, ""),
                )
            }

    private fun youtubeVideo(id: String): Video =
        Video(
            id = id,
            title = "Title $id",
            channelName = "Channel",
            channelId = "c1",
            thumbnailUrl = "",
            duration = 120,
            viewCount = 0,
            uploadDate = "",
        )
}
