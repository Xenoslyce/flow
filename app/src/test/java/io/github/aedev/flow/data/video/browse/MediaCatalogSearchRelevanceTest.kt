/*
 * Copyright (C) 2025-2026 Flow | A-EDev
 *
 * This file is part of Flow (https://github.com/Flow-Tube/Flow).
 */

package io.github.aedev.flow.data.video.browse

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test

class MediaCatalogSearchRelevanceTest {
    @Test
    fun `short alf query does not match mid-word or longer-word local records`() {
        val index = misleadingLocalIndex()

        for (query in listOf("alf", "ALF", "Alf", "  alf  ")) {
            assertWithMessage("all categories for $query").that(index.search(query)).isEmpty()
            for (category in VideoBrowseCategory.entries) {
                assertWithMessage("$category for $query").that(index.search(query, category)).isEmpty()
            }
        }
        assertThat(index.search("not-a-real-media-title-xyz")).isEmpty()
        assertThat(index.search("https")).isEmpty()
    }

    @Test
    fun `short query still matches exact whole-word titles and long substring matches`() {
        val index =
            MediaCatalogSearch.index(
                items =
                    listOf(
                        item("movies:alf", "ALF", VideoBrowseCategory.MOVIES),
                        item("tv:alf-movie", "ALF: The Movie", VideoBrowseCategory.TV_SERIES),
                        item("tv:the-alf-show", "The ALF Show", VideoBrowseCategory.TV_SERIES),
                        item("movies:alfred", "Alfred", VideoBrowseCategory.MOVIES),
                        item("sports:half-day", "Sofia: A Story of the Half-Day Ticket", VideoBrowseCategory.SPORTS),
                        item("movies:david", "McDavid", VideoBrowseCategory.MOVIES),
                        item("movies:a", "A", VideoBrowseCategory.MOVIES),
                    ),
            )

        assertThat(index.search("alf").map { it.primary.key })
            .containsExactly("movies:alf", "tv:alf-movie", "tv:the-alf-show")
            .inOrder()
        assertThat(index.search("alf", VideoBrowseCategory.TV_SERIES).map { it.primary.key })
            .containsExactly("tv:alf-movie", "tv:the-alf-show")
            .inOrder()
        assertThat(index.search("DAVID").map { it.primary.key }).containsExactly("movies:david")
        assertThat(index.search("a").map { it.primary.key }).containsExactly("movies:a")
    }

    @Test
    fun `short query does not match provider metadata fragments`() {
        val entry = entry("metadata:item", "Neutral Title", channelName = "Alfred Hitchcock Channel")
        val metadata =
            MediaCatalogMetadata(
                entries =
                    mapOf(
                        entry.key to
                            MediaCatalogEntryMetadata(
                                seriesTitle = "Half-Day Chronicles",
                                episodeTitle = "The Alferi Episode",
                                eventTitle = "Alfred Event",
                                channelName = "Halford Network",
                                providerNames = listOf("UbuWeb Film & Video"),
                                aliases = listOf("Halford Alias"),
                                identity =
                                    VideoCatalogIdentity(
                                        workId = "halfday-works-id",
                                        providerIds = mapOf("ubu" to "alferi"),
                                    ),
                            ),
                    ),
            )
        val index =
            MediaCatalogSearch.index(
                items = listOf(MediaCatalogItem(VideoBrowseCategory.MOVIES, entry)),
                metadata = metadata,
            )

        assertThat(index.search("alf")).isEmpty()
        assertThat(index.search("Neutral").map { it.primary.key }).containsExactly(entry.key)
        assertThat(index.search("Hitchcock").map { it.primary.key }).containsExactly(entry.key)
    }

    private fun misleadingLocalIndex(): MediaCatalogSearchIndex =
        MediaCatalogSearch.index(
            items =
                listOf(
                    item(
                        "486b11526a74:sofia-a-story-of-the-half-day-ticket",
                        "Sofia: A Story of the Half-Day Ticket",
                        VideoBrowseCategory.TV_SERIES,
                        VideoCatalogSource.ANANTPLAY_RECIPE,
                    ),
                    item("e0f55a231399:alferi", "Pierre Alferi", VideoBrowseCategory.MOVIES),
                    item("e0f55a231399:clah", "Alfred Clah", VideoBrowseCategory.MOVIES),
                    item("e0f55a231399:halford", "Marilyn Halford", VideoBrowseCategory.MOVIES),
                    item("e0f55a231399:jarry", "Alfred Jarry", VideoBrowseCategory.MOVIES),
                    item("e0f55a231399:leslie", "Alfred Leslie", VideoBrowseCategory.MOVIES),
                ),
        )

    private fun item(
        key: String,
        title: String,
        category: VideoBrowseCategory,
        source: VideoCatalogSource = VideoCatalogSource.PROVIDER_CATALOG,
    ): MediaCatalogItem = MediaCatalogItem(category, entry(key, title), source)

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
