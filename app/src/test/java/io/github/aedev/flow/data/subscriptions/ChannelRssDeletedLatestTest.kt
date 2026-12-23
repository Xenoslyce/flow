package io.github.aedev.flow.data.subscriptions

import org.junit.Assert.assertEquals
import org.junit.Test

/** When the last announced upload is gone from the feed, only an upload newer than that sighting rings. */
class ChannelRssDeletedLatestTest {
    private fun entry(
        id: String,
        publishedAt: Long,
    ) = ChannelRssEntry(videoId = id, title = id, thumbnailUrl = null, publishedAtMillis = publishedAt)

    @Test
    fun `deleting the latest upload does not re-announce the one before it`() {
        val feed = listOf(entry("older", publishedAt = 1_000L), entry("oldest", publishedAt = 500L))

        val fresh = ChannelRssParser.newEntriesSince(feed, lastVideoId = "deleted", lastSeenAtMillis = 2_000L)

        assertEquals(emptyList<ChannelRssEntry>(), fresh)
    }

    @Test
    fun `an upload after the last sighting still rings when the pointer aged out`() {
        val feed = listOf(entry("new", publishedAt = 3_000L), entry("older", publishedAt = 1_000L))

        val fresh = ChannelRssParser.newEntriesSince(feed, lastVideoId = "aged-out", lastSeenAtMillis = 2_000L)

        assertEquals(listOf("new"), fresh.map { it.videoId })
    }

    @Test
    fun `an entry with no date keeps the old behaviour`() {
        val feed = listOf(entry("undated", publishedAt = 0L))

        val fresh = ChannelRssParser.newEntriesSince(feed, lastVideoId = "aged-out", lastSeenAtMillis = 2_000L)

        assertEquals(listOf("undated"), fresh.map { it.videoId })
    }
}
