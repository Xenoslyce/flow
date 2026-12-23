/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlinx.coroutines.runBlocking
import org.junit.Test

class MediaCatalogSearchTest {
    @Test
    fun `approved recipe catalog is searchable in all five categories`() {
        val index = MediaCatalogSearch.recipeCatalog()
        val probes =
            listOf(
                VideoBrowseCategory.MOVIES to "mattarella",
                VideoBrowseCategory.ANIME to "beyblade",
                VideoBrowseCategory.TV_SERIES to "bob ross",
                VideoBrowseCategory.LIVE_TV to "retrostrange",
                VideoBrowseCategory.SPORTS to "olympic",
            )

        for ((category, query) in probes) {
            val all = index.search(query)
            assertWithMessage("cross-category hits for $query").that(all).isNotEmpty()
            assertWithMessage("category $category for $query")
                .that(all.any { category in it.categories })
                .isTrue()
            val narrowed = index.search(query, category)
            assertWithMessage("narrowed hits for $query").that(narrowed).isNotEmpty()
            assertWithMessage("narrowed categories for $query")
                .that(narrowed.all { it.categories == listOf(category) })
                .isTrue()
        }
    }

    @Test
    fun `one query returns matches across categories in catalog order and category narrows results`() {
        val index = MediaCatalogSearch.recipeCatalog()

        val gundam = index.search("GUNDAM")
        assertThat(gundam.map { it.primary.key })
            .containsAtLeast("video:YYqJMKhaLhk", "video:7jLv_j-m8F4")
        assertThat(gundam.flatMap { it.categories }.toSet())
            .containsAtLeast(VideoBrowseCategory.MOVIES, VideoBrowseCategory.ANIME)
        val movieGundam = gundam.indexOfFirst { it.primary.key == "video:YYqJMKhaLhk" }
        val animeGundam = gundam.indexOfFirst { it.primary.key == "video:7jLv_j-m8F4" }
        assertThat(movieGundam).isAtLeast(0)
        assertThat(animeGundam).isGreaterThan(movieGundam)

        val redBull = index.search("red bull")
        assertThat(redBull.map { it.primary.key })
            .containsAtLeast(
                "486b11526a74:red-bull-setlist-2026-chicago-feat-lil-yachty",
                "486b11526a74:planet-zebulon-mixtape",
                "486b11526a74:red-bull-bc-one-world-final-2026-toronto",
            )
        assertThat(
            redBull.single { it.primary.key == "486b11526a74:red-bull-setlist-2026-chicago-feat-lil-yachty" }.categories,
        ).containsExactly(VideoBrowseCategory.TV_SERIES)
        assertThat(
            redBull.single { it.primary.key == "486b11526a74:red-bull-bc-one-world-final-2026-toronto" }.categories,
        ).containsExactly(VideoBrowseCategory.SPORTS)

        val tv = index.search("red bull", VideoBrowseCategory.TV_SERIES)
        assertThat(tv.map { it.primary.key })
            .containsAtLeast(
                "486b11526a74:red-bull-setlist-2026-chicago-feat-lil-yachty",
                "486b11526a74:planet-zebulon-mixtape",
            )
        assertThat(tv.none { VideoBrowseCategory.SPORTS in it.categories }).isTrue()
        assertThat(tv.all { it.categories == listOf(VideoBrowseCategory.TV_SERIES) }).isTrue()

        val sports = index.search("red bull", VideoBrowseCategory.SPORTS)
        assertThat(sports.map { it.primary.key })
            .contains("486b11526a74:red-bull-bc-one-world-final-2026-toronto")
        assertThat(sports.all { it.categories == listOf(VideoBrowseCategory.SPORTS) }).isTrue()
        assertThat(index.search("red bull", VideoBrowseCategory.MOVIES)).isEmpty()
    }

    @Test
    fun `ranking puts exact and prefix ahead of word and substring matches while ties stay stable`() {
        val index =
            MediaCatalogSearch.index(
                listOf(
                    MediaCatalogItem(VideoBrowseCategory.MOVIES, entry("word-start", "A David Story")),
                    MediaCatalogItem(VideoBrowseCategory.MOVIES, entry("prefix", "Davidson")),
                    MediaCatalogItem(VideoBrowseCategory.MOVIES, entry("exact", "David")),
                    MediaCatalogItem(VideoBrowseCategory.MOVIES, entry("substring", "McDavid")),
                    MediaCatalogItem(VideoBrowseCategory.TV_SERIES, entry("word-later", "Not David")),
                ),
            )

        val hits = index.search("DAVID")

        assertThat(hits.map { it.primary.key })
            .containsExactly(
                "exact",
                "prefix",
                "word-start",
                "word-later",
                "substring",
            ).inOrder()
    }

    @Test
    fun `metadata normalizes title series episode channel event and provider queries`() {
        val entry =
            entry("fixture:show", "Episode Title", channelName = "Base Channel").copy(
                thumbnailUrl = "https://cdn.example.test/secret.mp4",
            )
        val metadata =
            MediaCatalogMetadata(
                entries =
                    mapOf(
                        entry.key to
                            MediaCatalogEntryMetadata(
                                identity =
                                    VideoCatalogIdentity(
                                        workId = "work-fixture",
                                        seriesId = "series-gundam",
                                        seasonNumber = 1,
                                        episodeNumber = 2,
                                        absoluteNumber = 5,
                                        recordingId = "recording-alpha",
                                        eventId = "event-summer-final",
                                        editionId = "director-cut",
                                        audioEditionId = "japanese-audio",
                                        channelId = "channel-fixture",
                                        providerIds = mapOf("tmdb" to "12345", "wikidata" to "Q999"),
                                    ),
                                seriesTitle = "Mobile Suit Gundam",
                                episodeTitle = "The Red Comet",
                                channelName = "Gundam Official",
                                eventTitle = "Summer Final",
                                providerNames = listOf("AnantPlay", "VersusMedia"),
                                aliases = listOf("Gundam Alias"),
                            ),
                    ),
            )
        val index =
            MediaCatalogSearch.index(
                items = listOf(MediaCatalogItem(VideoBrowseCategory.MOVIES, entry)),
                metadata = metadata,
            )
        val queries =
            listOf(
                "Mobile Suit Gundam",
                "series-gundam",
                "The Red Comet",
                "S01E02",
                "1x02",
                "episode 2",
                "absolute 5",
                "Gundam Official",
                "channel-fixture",
                "Summer Final",
                "event-summer-final",
                "tmdb:12345",
                "TMDB 12345",
                "Q999",
                "AnantPlay",
                "Gundam Alias",
            )

        for (query in queries) {
            assertWithMessage("metadata query $query")
                .that(index.search(query).map { it.primary.key })
                .containsExactly(entry.key)
        }
        assertThat(index.search("secret")).isEmpty()
        assertThat(index.search("example")).isEmpty()
        assertThat(index.search("https")).isEmpty()
    }

    @Test
    fun `accent case punctuation and apostrophe forms normalize`() {
        val entry = entry("normalized", "Resolución Café's Story", channelName = "Sci-Fi Channel")
        val index =
            MediaCatalogSearch.index(
                items = listOf(MediaCatalogItem(VideoBrowseCategory.MOVIES, entry)),
            )

        assertThat(index.search("resolucion cafe's").map { it.primary.key }).containsExactly(entry.key)
        assertThat(index.search("RESOLUCIÓN CAFÉS").map { it.primary.key }).containsExactly(entry.key)
        assertThat(index.search("SCI FI channel").map { it.primary.key }).containsExactly(entry.key)
    }

    @Test
    fun `multiple selections share one row by verified grouping identity and keep source choices`() {
        val recipeEntries = allRecipeEntries()
        val cineverse = recipeEntries.single { it.key == "a395b2f1b1ed:cineverse-tv" }
        val david = recipeEntries.single { it.key == "3e9f606713ef:david" }
        val alternate =
            david.copy(
                key = "fixture:david-alternate",
                title = "David Alternate Cut",
                channelName = "Official Film",
                origin = VideoEntryOrigin.ALTERNATIVE_OFFICIAL,
            )
        val metadata =
            MediaCatalogMetadata(
                entries =
                    listOf(david, alternate, cineverse).associate { entry ->
                        entry.key to
                            MediaCatalogEntryMetadata(
                                identity = VideoCatalogIdentity(workId = "work:david"),
                            )
                    },
            )
        val index =
            MediaCatalogSearch.index(
                items =
                    listOf(
                        MediaCatalogItem(VideoBrowseCategory.TV_SERIES, cineverse, VideoCatalogSource.ANANTPLAY_RECIPE),
                        MediaCatalogItem(VideoBrowseCategory.MOVIES, david, VideoCatalogSource.ANANTPLAY_RECIPE),
                        MediaCatalogItem(VideoBrowseCategory.MOVIES, alternate, VideoCatalogSource.YOUTUBE_SEARCH),
                    ),
                metadata = metadata,
            )

        val hit = index.search("david").single()

        assertThat(hit.selections.map(VideoCatalogEntry::key))
            .containsExactly(cineverse.key, david.key, alternate.key)
            .inOrder()
        assertThat(hit.primary.key).isEqualTo(david.key)
        assertThat(hit.categories).containsExactly(VideoBrowseCategory.TV_SERIES, VideoBrowseCategory.MOVIES)
        assertThat(hit.sources)
            .containsExactly(VideoCatalogSource.ANANTPLAY_RECIPE, VideoCatalogSource.YOUTUBE_SEARCH)
            .inOrder()
        assertThat(hit.selections.first().availability).isEqualTo(VideoEntryAvailability.UNAVAILABLE)
        assertThat(hit.selections.first().playback).isEqualTo(VideoCatalogPlayback.Unavailable)
        assertThat(hit.selections.first().format).isEqualTo(VideoEntryFormat.METADATA_ONLY)
        assertThat(
            index
                .search("cineverse")
                .single()
                .primary.key,
        ).isEqualTo(david.key)
    }

    @Test
    fun `unavailable recipe entries stay searchable with availability format and playback intact`() {
        val index = MediaCatalogSearch.recipeCatalog()

        val hit = index.search("cineverse").single()

        assertThat(hit.primary.key).isEqualTo("a395b2f1b1ed:cineverse-tv")
        assertThat(hit.primary.availability).isEqualTo(VideoEntryAvailability.UNAVAILABLE)
        assertThat(hit.primary.playback).isEqualTo(VideoCatalogPlayback.Unavailable)
        assertThat(hit.primary.format).isEqualTo(VideoEntryFormat.METADATA_ONLY)
        assertThat(hit.categories).containsExactly(VideoBrowseCategory.TV_SERIES)
    }

    @Test
    fun `duplicate entry keys stay one row while category and source choices are retained`() {
        val duplicate = entry("duplicate", "Repeat Me")
        val index =
            MediaCatalogSearch.index(
                listOf(
                    MediaCatalogItem(VideoBrowseCategory.MOVIES, duplicate, VideoCatalogSource.ANANTPLAY_RECIPE),
                    MediaCatalogItem(VideoBrowseCategory.MOVIES, duplicate, VideoCatalogSource.YOUTUBE_SEARCH),
                ),
            )

        val hit = index.search("repeat me").single()

        assertThat(hit.selections).containsExactly(duplicate)
        assertThat(hit.categories).containsExactly(VideoBrowseCategory.MOVIES)
        assertThat(hit.sources)
            .containsExactly(VideoCatalogSource.ANANTPLAY_RECIPE, VideoCatalogSource.YOUTUBE_SEARCH)
            .inOrder()
    }

    @Test
    fun `blank and unmatched queries return no results`() {
        val index = MediaCatalogSearch.recipeCatalog()

        assertThat(index.search("")).isEmpty()
        assertThat(index.search("   ")).isEmpty()
        assertThat(index.search("!!!")).isEmpty()
        assertThat(index.search("not-a-real-catalog-title-xyz")).isEmpty()
        assertThat(index.search("not-a-real-catalog-title-xyz", VideoBrowseCategory.ANIME)).isEmpty()
        assertThat(index.search("david", VideoBrowseCategory.SPORTS)).isEmpty()
    }

    @Test
    fun `provider loader reads all recipe categories through typed recipe inputs only and search calls no provider`() =
        runBlocking {
            val inputs = mutableListOf<VideoProviderInput>()
            val provider =
                VideoCatalogProvider { input ->
                    inputs += input
                    val recipe =
                        input as? VideoProviderInput.AnantPlayRecipe
                            ?: error("unexpected provider input $input")
                    val category = recipe.input.category
                    ProviderCatalogPage.Loaded(
                        source = VideoCatalogSource.ANANTPLAY_RECIPE,
                        entries =
                            listOf(
                                entry(
                                    key = "expanded:${category.name}:${recipe.recipeId}",
                                    title = "Expanded ${category.name} ${recipe.recipeId}",
                                ),
                            ),
                    )
                }

            val index = MediaCatalogSearch.loadRecipeCatalog(provider)

            assertThat(inputs).isNotEmpty()
            assertThat(inputs.all { it is VideoProviderInput.AnantPlayRecipe }).isTrue()
            val recipeInputs = inputs.filterIsInstance<VideoProviderInput.AnantPlayRecipe>()
            assertThat(recipeInputs.all { it.input is VideoRecipeInput.Browse }).isTrue()
            assertThat(recipeInputs.map { it.input.category }.distinct())
                .containsExactlyElementsIn(VideoBrowseCategory.entries)
                .inOrder()
            val callsAfterLoad = inputs.size

            val hits = index.search("expanded sports")

            assertThat(hits).isNotEmpty()
            assertThat(hits.any { VideoBrowseCategory.SPORTS in it.categories }).isTrue()
            assertThat(inputs).hasSize(callsAfterLoad)
        }

    private fun allRecipeEntries(): List<VideoCatalogEntry> =
        VideoBrowseCategory.entries.flatMap { category ->
            AnantPlayRecipeCatalog.recipeIdsFor(category).flatMap { recipeId ->
                AnantPlayRecipeCatalog.entriesFor(
                    recipeId = recipeId,
                    input = VideoRecipeInput.Browse(category = category, query = ""),
                )
            }
        }

    private fun entry(
        key: String,
        title: String,
        channelName: String = "",
    ): VideoCatalogEntry =
        VideoCatalogEntry(
            key = key,
            thumbnailId = key,
            title = title,
            channelName = channelName,
            thumbnailUrl = "",
            durationSeconds = 0,
            availability = VideoEntryAvailability.UNAVAILABLE,
            playback = VideoCatalogPlayback.Unavailable,
        )
}
