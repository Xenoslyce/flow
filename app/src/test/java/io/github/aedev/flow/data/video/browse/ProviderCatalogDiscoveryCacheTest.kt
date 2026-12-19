/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class ProviderCatalogDiscoveryCacheTest {
    @Test
    fun `successful discovery is cached and concurrent callers share one fetch`() =
        runBlocking {
            val calls = AtomicInteger(0)
            val replyStarted = CountDownLatch(1)
            val fetcher =
                object : RecipePageFetcher {
                    override fun fetch(url: String): String = error("unexpected one-arg fetch")

                    override fun fetch(
                        recipeId: String,
                        url: String,
                    ): String {
                        calls.incrementAndGet()
                        replyStarted.countDown()
                        check(replyStarted.await(2, TimeUnit.SECONDS))
                        return redBullRevalidationPage()
                    }
                }
            val discovery = RedBullCatalogDiscovery(fetcher, Dispatchers.IO)

            val results =
                List(4) {
                    async(Dispatchers.IO) { discovery.discover() }
                }.awaitAll()

            assertThat(results.all { it is ProviderCatalogDiscoveryResult.Loaded }).isTrue()
            val first = results.first() as ProviderCatalogDiscoveryResult.Loaded
            assertThat(first.records.map(ProviderCatalogRecord::stableId))
                .containsExactly("slug-a", "slug-b", "slug-c", "slug-d", "slug-e", "slug-f")
                .inOrder()
            assertThat(calls.get()).isEqualTo(1)
            assertThat(discovery.discover()).isEqualTo(first)
            assertThat(calls.get()).isEqualTo(1)
        }

    @Test
    fun `cached playable record lookup requires exact slug content id and playable state`() =
        runBlocking {
            val discovery =
                RedBullCatalogDiscovery(
                    object : RecipePageFetcher {
                        override fun fetch(url: String): String = error("unexpected one-arg fetch")

                        override fun fetch(
                            recipeId: String,
                            url: String,
                        ): String = redBullRevalidationPage()
                    },
                    Dispatchers.IO,
                )
            assertThat(
                discovery.cachedPlayableRecord(
                    AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                    VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, "slug-b"),
                    "rrn:content:videos:bbb",
                ),
            ).isNull()

            discovery.discover()

            val matched =
                discovery.cachedPlayableRecord(
                    AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                    VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, "slug-b"),
                    "rrn:content:videos:bbb",
                )
            assertThat(matched?.stableId).isEqualTo("slug-b")
            assertThat(matched?.format).isEqualTo(VideoEntryFormat.ORIGINAL_VOD)
            assertThat(
                discovery.cachedPlayableRecord(
                    AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                    VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, "slug-b"),
                    "rrn:content:videos:aaa",
                ),
            ).isNull()
            assertThat(
                discovery.cachedPlayableRecord(
                    AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                    VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, "slug-a"),
                    "rrn:content:videos:aaa",
                ),
            ).isNull()
            assertThat(
                discovery.cachedPlayableRecord(
                    AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                    VideoRecipeInput.Title(VideoBrowseCategory.MOVIES, "slug-b"),
                    "rrn:content:videos:bbb",
                ),
            ).isNull()
            assertThat(
                discovery.cachedPlayableRecord(
                    AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                    VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, "../slug-b"),
                    "rrn:content:videos:bbb",
                ),
            ).isNull()
            assertThat(
                discovery.cachedPlayableRecord(
                    AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA,
                    VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, "slug-b"),
                    "rrn:content:videos:bbb",
                ),
            ).isNull()

            val replay =
                discovery.cachedPlayableRecord(
                    AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                    VideoRecipeInput.Title(VideoBrowseCategory.TV_SERIES, "slug-e"),
                    "rrn:content:live-videos:eee",
                )
            assertThat(replay?.availability).isEqualTo(VideoEntryAvailability.PLAYABLE)
            assertThat(replay?.format).isEqualTo(VideoEntryFormat.ORIGINAL_REPLAY)
        }
}
