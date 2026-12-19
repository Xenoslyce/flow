/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ProviderCatalogRevalidationTest {
    @Test
    fun `matching requires the exact slug content id and manifest without unrelated fallback`() {
        val idA = "rrn:content:videos:aaa"
        val idB = "rrn:content:videos:bbb"
        val idE = "rrn:content:live-videos:eee"
        val linkId = "rrn:content:event-profiles:zzz"
        val duplicateA = "rrn:content:videos:111"
        val page = redBullRevalidationPage()
        val parsed = parseRedBullCatalogPage(page)
        val bySlug = parsed.records.associateBy(ProviderCatalogRecord::stableId)

        assertThat(bySlug.keys)
            .containsExactly("slug-a", "slug-b", "slug-c", "slug-d", "slug-e", "slug-f")
            .inOrder()
        assertThat(bySlug.getValue("slug-a").availability).isEqualTo(VideoEntryAvailability.UNAVAILABLE)
        assertThat(bySlug.getValue("slug-b").availability).isEqualTo(VideoEntryAvailability.PLAYABLE)
        assertThat(bySlug.getValue("slug-c").availability).isEqualTo(VideoEntryAvailability.UNAVAILABLE)
        assertThat(bySlug.getValue("slug-d").availability).isEqualTo(VideoEntryAvailability.UNAVAILABLE)
        assertThat(bySlug.getValue("slug-f").availability).isEqualTo(VideoEntryAvailability.UNAVAILABLE)
        assertThat(bySlug.getValue("slug-e").availability).isEqualTo(VideoEntryAvailability.PLAYABLE)
        assertThat(bySlug.getValue("slug-e").format).isEqualTo(VideoEntryFormat.ORIGINAL_REPLAY)
        assertThat(parsed.manifestUrls.keys).doesNotContain(idA)
        assertThat(parsed.manifestUrls.keys).containsAtLeast(idB, idE, duplicateA)

        val searchIndex = ProviderCatalogMapping.searchIndex(parsed.records)
        val unmatched = searchIndex.search("No manifest").single()
        assertThat(unmatched.primary.availability).isEqualTo(VideoEntryAvailability.UNAVAILABLE)
        assertThat(unmatched.primary.playback).isEqualTo(VideoCatalogPlayback.Unavailable)
        assertThat(unmatched.primary.format).isEqualTo(VideoEntryFormat.METADATA_ONLY)

        assertThat(revalidate("slug-a"))
            .isEqualTo(ProviderCatalogRevalidation.Failed(ProviderRevalidationFailure.NOT_PLAYABLE))
        assertThat(revalidate("slug-c"))
            .isEqualTo(ProviderCatalogRevalidation.Failed(ProviderRevalidationFailure.NOT_PLAYABLE))
        assertThat(revalidate("slug-d"))
            .isEqualTo(ProviderCatalogRevalidation.Failed(ProviderRevalidationFailure.NOT_PLAYABLE))
        assertThat(revalidate("slug-f"))
            .isEqualTo(ProviderCatalogRevalidation.Failed(ProviderRevalidationFailure.NOT_PLAYABLE))
        assertThat(revalidate("dup-slug"))
            .isEqualTo(ProviderCatalogRevalidation.Failed(ProviderRevalidationFailure.NOT_FOUND))
        assertThat(revalidate("missing-slug"))
            .isEqualTo(ProviderCatalogRevalidation.Failed(ProviderRevalidationFailure.NOT_FOUND))

        val matched = revalidate("slug-b") as ProviderCatalogRevalidation.Verified
        assertThat(matched.record.providerContentId).isEqualTo(idB)
        assertThat(matched.manifestUrl).isEqualTo(redBullManifestUrl(idB))
        assertThat(revalidate("slug-b", expectedContentId = idB))
            .isEqualTo(matched)
        assertThat(revalidate("slug-b", expectedContentId = idA))
            .isEqualTo(ProviderCatalogRevalidation.Failed(ProviderRevalidationFailure.METADATA_MISMATCH))

        val replay = revalidate("slug-e") as ProviderCatalogRevalidation.Verified
        assertThat(replay.record.providerContentId).isEqualTo(idE)
        assertThat(replay.manifestUrl).isEqualTo(redBullManifestUrl(idE))
        assertThat(replay.record.providerContentId).isNotEqualTo(linkId)

        assertThat(
            revalidateRedBullCatalogPage(
                html = page,
                recipeId = "unknown",
                category = VideoBrowseCategory.TV_SERIES,
                stableId = "slug-b",
            ),
        ).isEqualTo(ProviderCatalogRevalidation.Failed(ProviderRevalidationFailure.UNKNOWN_RECIPE))
        assertThat(
            revalidateRedBullCatalogPage(
                html = page,
                recipeId = AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                category = VideoBrowseCategory.MOVIES,
                stableId = "slug-b",
            ),
        ).isEqualTo(ProviderCatalogRevalidation.Failed(ProviderRevalidationFailure.UNSUPPORTED))
        assertThat(
            revalidateRedBullCatalogPage(
                html = page,
                recipeId = AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                category = VideoBrowseCategory.TV_SERIES,
                stableId = "../bad",
            ),
        ).isEqualTo(ProviderCatalogRevalidation.Failed(ProviderRevalidationFailure.INVALID_ID))
        assertThat(
            revalidateRedBullCatalogPage(
                html = page,
                recipeId = AnantPlayRecipeCatalog.RECIPE_RED_BULL,
                category = VideoBrowseCategory.TV_SERIES,
                stableId = "slug-b",
                expectedContentId = "not-a-content-id",
            ),
        ).isEqualTo(ProviderCatalogRevalidation.Failed(ProviderRevalidationFailure.INVALID_ID))
    }

    @Test
    fun `non playable upcoming and title only live clues keep honest labels and no youtube playback`() {
        val clipId = "rrn:content:videos:n1"
        val unplayableId = "rrn:content:videos:n2"
        val missingFlagId = "rrn:content:videos:n3"
        val filmId = "rrn:content:films:n4"
        val upcomingId = "rrn:content:live-videos:n5"
        val tbaId = "rrn:content:videos:n6"
        val liveTitleId = "rrn:content:live-videos:n7"
        val episodeId = "rrn:content:episode-videos:n8"
        val page =
            redBullPage(
                objects =
                    listOf(
                        redBullContentObject(clipId, "no-manifest", "No Manifest", "clip", playable = true),
                        redBullContentObject(
                            unplayableId,
                            "not-playable",
                            "Not Playable",
                            "clip",
                            playable = false,
                        ),
                        redBullContentObject(
                            missingFlagId,
                            "missing-playable-flag",
                            "Missing Playable Flag",
                            "clip",
                            playable = null,
                        ),
                        redBullContentObject(
                            id = "page:$filmId",
                            slug = "film-not-playable",
                            title = "Film Not Playable",
                            contentType = "film",
                            type = "page",
                            playable = false,
                        ),
                        redBullContentObject(
                            id = upcomingId,
                            slug = "upcoming-event",
                            title = "Upcoming Event",
                            contentType = "live_program",
                            playable = true,
                            badges = listOf("upcoming"),
                        ),
                        redBullContentObject(
                            id = tbaId,
                            slug = "tba-clip",
                            title = "TBA Clip",
                            contentType = "clip",
                            playable = true,
                            badges = listOf("time_tba"),
                        ),
                        redBullContentObject(
                            id = liveTitleId,
                            slug = "livestream-title",
                            title = "Livestream Recording",
                            contentType = "live_program",
                            playable = true,
                        ),
                        redBullContentObject(
                            id = episodeId,
                            slug = "episode-1",
                            title = "Episode One",
                            contentType = "episode",
                            playable = true,
                            showName = "Some Show",
                            season = 1,
                            episode = 1,
                        ),
                    ),
                manifests =
                    listOf(
                        redBullManifestUrl(unplayableId),
                        redBullManifestUrl(missingFlagId),
                        redBullManifestUrl(filmId),
                        redBullManifestUrl(upcomingId),
                        redBullManifestUrl(tbaId),
                        redBullManifestUrl(liveTitleId),
                        redBullManifestUrl(episodeId),
                    ),
            )
        val records = parseRedBullCatalogPage(page).records.associateBy(ProviderCatalogRecord::stableId)

        assertThat(records.getValue("no-manifest").availability).isEqualTo(VideoEntryAvailability.UNAVAILABLE)
        assertThat(records.getValue("no-manifest").format).isEqualTo(VideoEntryFormat.METADATA_ONLY)
        assertThat(records.getValue("not-playable").availability).isEqualTo(VideoEntryAvailability.UNAVAILABLE)
        assertThat(records.getValue("missing-playable-flag").availability)
            .isEqualTo(VideoEntryAvailability.UNAVAILABLE)
        assertThat(records.getValue("film-not-playable").availability)
            .isEqualTo(VideoEntryAvailability.UNAVAILABLE)
        assertThat(records.getValue("upcoming-event").availability)
            .isEqualTo(VideoEntryAvailability.UPCOMING)
        assertThat(records.getValue("upcoming-event").format)
            .isEqualTo(VideoEntryFormat.METADATA_ONLY)
        assertThat(records.getValue("tba-clip").availability)
            .isEqualTo(VideoEntryAvailability.UPCOMING)
        assertThat(records.getValue("livestream-title").availability)
            .isEqualTo(VideoEntryAvailability.PLAYABLE)
        assertThat(records.getValue("livestream-title").format)
            .isEqualTo(VideoEntryFormat.ORIGINAL_VOD)
        assertThat(records.getValue("episode-1").format)
            .isEqualTo(VideoEntryFormat.ORIGINAL_VOD)
        assertThat(records.getValue("episode-1").format)
            .isNotEqualTo(VideoEntryFormat.OFFICIAL_FULL_EPISODE)
        assertThat(records.getValue("episode-1").format)
            .isNotEqualTo(VideoEntryFormat.SHORT_CLIP)

        val index = ProviderCatalogMapping.searchIndex(records.values.toList())
        val mappedEntries = records.values.map { it.toMediaCatalogItem(VideoBrowseCategory.TV_SERIES).entry }
        assertThat(
            mappedEntries.none { entry ->
                entry.playback is VideoCatalogPlayback.YouTubeVideo ||
                    entry.playback is VideoCatalogPlayback.YouTubePlaylist
            },
        ).isTrue()
        val upcomingHit = index.search("Upcoming Event").single()
        assertThat(upcomingHit.primary.availability).isEqualTo(VideoEntryAvailability.UPCOMING)
        assertThat(upcomingHit.primary.playback).isEqualTo(VideoCatalogPlayback.Unavailable)
        assertThat(upcomingHit.primary.format).isEqualTo(VideoEntryFormat.METADATA_ONLY)
        val notPlayable = index.search("Film Not Playable").single()
        assertThat(notPlayable.primary.availability).isEqualTo(VideoEntryAvailability.UNAVAILABLE)
        assertThat(notPlayable.primary.playback).isEqualTo(VideoCatalogPlayback.Unavailable)
        assertThat(
            index
                .search("Livestream Recording")
                .single()
                .primary.availability,
        ).isEqualTo(VideoEntryAvailability.PLAYABLE)
    }

    private fun revalidate(
        stableId: String,
        expectedContentId: String? = null,
    ): ProviderCatalogRevalidation =
        revalidateRedBullCatalogPage(
            html = redBullRevalidationPage(),
            recipeId = AnantPlayRecipeCatalog.RECIPE_RED_BULL,
            category = VideoBrowseCategory.TV_SERIES,
            stableId = stableId,
            expectedContentId = expectedContentId,
        )
}
