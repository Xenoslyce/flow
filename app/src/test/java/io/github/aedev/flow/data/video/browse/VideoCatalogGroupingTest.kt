/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test

class VideoCatalogGroupingTest {
    @Test
    fun `actual catalog picks without verified metadata stay one row each on entry keys`() {
        val entries = allCatalogEntries()

        val groups = VideoCatalogGrouping.group(entries)

        assertThat(groups).hasSize(entries.size)
        assertThat(groups.map(VideoCatalogGroup::key)).isEqualTo(entries.map(VideoCatalogEntry::key))
        assertThat(groups.none(VideoCatalogGroup::hasMultipleSelections)).isTrue()
        assertThat(groups.all { it.identity == null }).isTrue()
        assertThat(groups.flatMap(VideoCatalogGroup::selections)).isEqualTo(entries)
    }

    @Test
    fun `identical titles and incomplete identity fields never merge entries`() {
        val david = entry(davidKey)
        val sameTitle = entry(cineverseKey).copy(title = david.title, channelName = david.channelName)
        val incompleteIdentity = VideoCatalogIdentity(editionId = "standard", audioEditionId = "original", channelId = "channel-x")

        val groups =
            VideoCatalogGrouping.group(
                entries = listOf(david, sameTitle),
                identities = mapOf(david.key to incompleteIdentity, sameTitle.key to incompleteIdentity),
            )

        assertThat(groups).hasSize(2)
        assertThat(groups.map(VideoCatalogGroup::key)).containsExactly(david.key, sameTitle.key).inOrder()
        assertThat(groups.all { it.identity == null }).isTrue()
    }

    @Test
    fun `series identity needs an episode or absolute number before grouping`() {
        val first = entry(davidKey)
        val second = entry(gundamFilmKey)
        val seriesOnly = VideoCatalogIdentity(seriesId = "series-fixture", seasonNumber = 1)

        val groups =
            VideoCatalogGrouping.group(
                entries = listOf(first, second),
                identities = mapOf(first.key to seriesOnly, second.key to seriesOnly),
            )

        assertThat(groups).hasSize(2)
        assertThat(groups.map(VideoCatalogGroup::key)).containsExactly(first.key, second.key).inOrder()
    }

    @Test
    fun `matching verified identity merges selections while preserving each entry`() {
        val original = entry(davidKey)
        val alternative = original.copy(key = "fixture:alternate", origin = VideoEntryOrigin.ALTERNATIVE_OFFICIAL)
        val identity =
            VideoCatalogIdentity(
                workId = " work:fixture ",
                editionId = "short-film",
                audioEditionId = "original",
                channelId = "channel-fixture",
                providerIds = mapOf("tmdb" to " fixture-1 "),
            )

        val groups =
            VideoCatalogGrouping.group(
                entries = listOf(original, alternative),
                identities = mapOf(original.key to identity, alternative.key to identity),
            )

        assertThat(groups).hasSize(1)
        val group = groups.single()
        assertThat(group.hasMultipleSelections).isTrue()
        assertThat(group.key).startsWith("metadata:")
        assertThat(group.identity).isEqualTo(identity.copy(workId = "work:fixture", providerIds = mapOf("tmdb" to "fixture-1")))
        assertThat(group.selections).containsExactly(original, alternative).inOrder()
        assertThat(group.primary).isEqualTo(original)
        assertThat(group.title).isEqualTo(original.title)
    }

    @Test
    fun `playable selection becomes primary while unavailable metadata stays in the row`() {
        val unavailable = entry(cineverseKey)
        val playable = entry(davidKey)
        val identity = VideoCatalogIdentity(workId = "fixture:shared-work")

        val groups =
            VideoCatalogGrouping.group(
                entries = listOf(unavailable, playable),
                identities = mapOf(unavailable.key to identity, playable.key to identity),
            )

        val group = groups.single()
        assertThat(group.primary).isEqualTo(playable)
        assertThat(group.selections).containsExactly(unavailable, playable).inOrder()
        assertThat(unavailable.availability).isEqualTo(VideoEntryAvailability.UNAVAILABLE)
        assertThat(unavailable.format).isEqualTo(VideoEntryFormat.METADATA_ONLY)
        assertThat(unavailable.playback).isEqualTo(VideoCatalogPlayback.Unavailable)
        assertThat(playable.availability).isEqualTo(VideoEntryAvailability.PLAYABLE)
    }

    @Test
    fun `every identity facet separates rows when it differs`() {
        val first = entry(davidKey)
        val second = entry(gundamFilmKey)
        val base =
            VideoCatalogIdentity(
                workId = "work-fixture",
                seriesId = "series-fixture",
                seasonNumber = 1,
                episodeNumber = 1,
                absoluteNumber = 1,
                recordingId = "recording-fixture",
                eventId = "event-fixture",
                editionId = "edition-fixture",
                audioEditionId = "audio-fixture",
                channelId = "channel-fixture",
                providerIds = mapOf("fixture" to "1"),
            )
        val variations =
            mapOf(
                "work" to base.copy(workId = "other-work"),
                "series" to base.copy(seriesId = "other-series"),
                "season" to base.copy(seasonNumber = 2),
                "episode" to base.copy(episodeNumber = 2),
                "absolute" to base.copy(absoluteNumber = 2),
                "recording" to base.copy(recordingId = "other-recording"),
                "event" to base.copy(eventId = "other-event"),
                "edition" to base.copy(editionId = "other-edition"),
                "audio" to base.copy(audioEditionId = "other-audio"),
                "channel" to base.copy(channelId = "other-channel"),
                "providerIds" to base.copy(providerIds = mapOf("fixture" to "2")),
            )

        val matching =
            VideoCatalogGrouping.group(
                entries = listOf(first, second),
                identities = mapOf(first.key to base, second.key to base),
            )
        assertThat(matching).hasSize(1)

        for ((facet, changed) in variations) {
            val groups =
                VideoCatalogGrouping.group(
                    entries = listOf(first, second),
                    identities = mapOf(first.key to base, second.key to changed),
                )
            assertWithMessage("changed $facet").that(groups).hasSize(2)
            assertWithMessage("keys for $facet")
                .that(groups.map(VideoCatalogGroup::key))
                .containsNoDuplicates()
            assertWithMessage("selections for $facet")
                .that(groups.map { it.selections.single() })
                .containsExactly(first, second)
                .inOrder()
        }
    }

    @Test
    fun `common series episode and shared provider ids provide reliable anchors`() {
        val first = entry(davidKey)
        val second = entry(gundamFilmKey)
        val seriesEpisode =
            VideoCatalogIdentity(
                seriesId = "series-fixture",
                seasonNumber = 1,
                episodeNumber = 3,
            )
        val providerOnly = VideoCatalogIdentity(providerIds = mapOf("wikidata" to "Q-fixture"))

        val seriesGroups =
            VideoCatalogGrouping.group(
                entries = listOf(first, second),
                identities = mapOf(first.key to seriesEpisode, second.key to seriesEpisode),
            )
        assertThat(seriesGroups).hasSize(1)
        assertThat(seriesGroups.single().identity).isEqualTo(seriesEpisode)

        val providerGroups =
            VideoCatalogGrouping.group(
                entries = listOf(first, second),
                identities = mapOf(first.key to providerOnly, second.key to providerOnly),
            )
        assertThat(providerGroups).hasSize(1)
        assertThat(providerGroups.single().identity).isEqualTo(providerOnly)
    }

    @Test
    fun `invalid or blank metadata falls back to entry keys`() {
        val first = entry(davidKey)
        val second = entry(gundamFilmKey)
        val negativeSeason = VideoCatalogIdentity(workId = "work-fixture", seasonNumber = -1)
        val blankProviderId = VideoCatalogIdentity(providerIds = mapOf(" " to "id", "tmdb" to " "))

        val negativeGroups =
            VideoCatalogGrouping.group(
                entries = listOf(first, second),
                identities = mapOf(first.key to negativeSeason, second.key to negativeSeason),
            )
        assertThat(negativeGroups.map(VideoCatalogGroup::key)).containsExactly(first.key, second.key).inOrder()
        assertThat(negativeGroups.all { it.identity == null }).isTrue()

        val blankGroups =
            VideoCatalogGrouping.group(
                entries = listOf(first, second),
                identities = mapOf(first.key to blankProviderId, second.key to blankProviderId),
            )
        assertThat(blankGroups.map(VideoCatalogGroup::key)).containsExactly(first.key, second.key).inOrder()
        assertThat(blankGroups.all { it.identity == null }).isTrue()
    }

    @Test
    fun `live and replay selections keep availability format notes and playback intact`() {
        val live = entry(retroLiveKey)
        val replay = entry(redBullReplayKey)
        val eventIdentity =
            VideoCatalogIdentity(
                eventId = "event-fixture",
                channelId = "channel-fixture",
            )

        val group =
            VideoCatalogGrouping
                .group(
                    entries = listOf(live, replay),
                    identities = mapOf(live.key to eventIdentity, replay.key to eventIdentity),
                ).single()

        assertThat(group.selections).containsExactly(live, replay).inOrder()
        assertThat(live.availability).isEqualTo(VideoEntryAvailability.LIVE)
        assertThat(live.format).isEqualTo(VideoEntryFormat.ORIGINAL_LIVE)
        assertThat(live.playback).isEqualTo(
            VideoCatalogPlayback.AnantPlayRecipeStream(
                recipeId = AnantPlayRecipeCatalog.RECIPE_RETROSTRANGE,
                input = VideoRecipeInput.Live(VideoBrowseCategory.LIVE_TV, "retrostrange-tv"),
            ),
        )
        assertThat(replay.availability).isEqualTo(VideoEntryAvailability.PLAYABLE)
        assertThat(replay.format).isEqualTo(VideoEntryFormat.ORIGINAL_REPLAY)
        assertThat(replay.playback).isEqualTo(
            VideoCatalogPlayback.AnantPlayRecipeStream(
                recipeId = AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                input = VideoRecipeInput.Title(VideoBrowseCategory.SPORTS, "red-bull-bc-one-world-final-2026-toronto"),
            ),
        )
    }

    @Test
    fun `duplicate entry keys are represented once`() {
        val entry = entry(davidKey)

        val groups = VideoCatalogGrouping.group(listOf(entry, entry))

        assertThat(groups).hasSize(1)
        assertThat(groups.single().selections).containsExactly(entry)
    }

    @Test
    fun `blank entry keys never merge with each other`() {
        val first = entry(davidKey).copy(key = "")
        val second = entry(gundamFilmKey).copy(key = "")

        val groups = VideoCatalogGrouping.group(listOf(first, second))

        assertThat(groups).hasSize(2)
        assertThat(groups.flatMap(VideoCatalogGroup::selections)).containsExactly(first, second).inOrder()
    }

    private fun allCatalogEntries(): List<VideoCatalogEntry> =
        VideoBrowseCategory.entries.flatMap { category ->
            AnantPlayRecipeCatalog
                .recipeIdsFor(category)
                .flatMap { recipeId ->
                    AnantPlayRecipeCatalog.entriesFor(
                        recipeId = recipeId,
                        input = VideoRecipeInput.Browse(category, ""),
                    )
                }
        }

    private fun entry(key: String): VideoCatalogEntry = allCatalogEntries().single { it.key == key }

    private val davidKey = "${AnantPlayRecipeCatalog.RECIPE_VERSUS_MEDIA}:david"
    private val cineverseKey = "${AnantPlayRecipeCatalog.RECIPE_CINEVERSE}:cineverse-tv"
    private val gundamFilmKey = "video:YYqJMKhaLhk"
    private val retroLiveKey = "${AnantPlayRecipeCatalog.RECIPE_RETROSTRANGE}:retrostrange-tv"
    private val redBullReplayKey = "${AnantPlayRecipeCatalog.RECIPE_RED_BULL}:red-bull-bc-one-world-final-2026-toronto"
}
