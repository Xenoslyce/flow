package io.github.aedev.flow.data.local

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.scrobble.history.HistoryDedupe
import io.github.aedev.flow.data.scrobble.history.HistoryKeyCache
import io.github.aedev.flow.data.scrobble.history.HistorySource
import io.github.aedev.flow.data.scrobble.history.ImportedListen
import io.github.aedev.flow.data.scrobble.history.ListenFingerprints
import io.github.aedev.flow.data.scrobble.history.OwnPlays
import org.junit.Test

/**
 * Undated Takeout HTML music watches get deterministic synthetic stamps (ULTRA-038b): the same
 * export stamps the same on a later day (so fingerprints match and nothing double-learns), and the
 * estimated times sit far in the past so they never claim recent listening.
 */
class HtmlMusicWatchesTest {
    private val now = 1_800_000_000_000L
    private val tomorrow = now + 86_400_000L

    private fun watch(
        id: String,
        offset: Long = 0L,
    ) = TakeoutWatch(
        videoId = id,
        title = "Song $id",
        channelName = "Artist $id",
        channelId = "UC$id",
        watchedAt = now - offset,
        isMusic = true,
    )

    @Test
    fun `the same undated export gets the same stamps tomorrow at 120 second spacing`() {
        val today = HtmlMusicWatches().stamp(listOf(watch("a"), watch("b"), watch("c")))
        val tomorrowStamps = HtmlMusicWatches().stamp(listOf(watch("a", 5L), watch("b", 4L), watch("c", 3L)))

        assertThat(today.map { it.watchedAt }).isEqualTo(tomorrowStamps.map { it.watchedAt })
        assertThat(today[0].watchedAt - today[1].watchedAt).isEqualTo(HtmlMusicWatches.SPACING_MS)
        assertThat(today[1].watchedAt - today[2].watchedAt).isEqualTo(HtmlMusicWatches.SPACING_MS)
    }

    @Test
    fun `estimated stamps stay far outside recent listening time`() {
        val stamped = HtmlMusicWatches().stamp(listOf(watch("a")))

        assertThat(stamped.single().watchedAt).isLessThan(now - 365L * 24 * 3_600_000L)
    }

    @Test
    fun `reimporting the identical export tomorrow teaches nothing twice`() {
        val first =
            HtmlMusicWatches().stamp(listOf(watch("a"), watch("b"))).map {
                ImportedListen(it.channelName, it.title, it.watchedAt, HistorySource.YOUTUBE_MUSIC, it.videoId)
            }
        val cache = HistoryKeyCache()
        val batch = HistoryDedupe.dedupe(first, ListenFingerprints(), OwnPlays.NONE, now, cache)
        val prints = ListenFingerprints().plus(batch.keys, batch.listens)
        val againListens =
            HtmlMusicWatches().stamp(listOf(watch("a"), watch("b"))).map {
                ImportedListen(it.channelName, it.title, it.watchedAt, HistorySource.YOUTUBE_MUSIC, it.videoId)
            }

        val again = HistoryDedupe.dedupe(againListens, prints, OwnPlays.NONE, tomorrow, cache)

        assertThat(batch.listens).hasSize(2)
        assertThat(again.listens).isEmpty()
        assertThat(again.known).isEqualTo(2)
    }
}
