package io.github.aedev.flow.ui.screens.playlists

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.model.Video
import org.junit.Test
import kotlin.random.Random

class WatchLaterPickTest {
    private fun video(
        id: String,
        duration: Int = 600,
        isLive: Boolean = false,
        isUpcoming: Boolean = false,
        isScheduledLive: Boolean = false,
        isCatalogOnly: Boolean = false,
        membersOnlyText: String? = null,
    ) = Video(
        id = id,
        title = "Title $id",
        channelName = "Channel",
        channelId = "ch-$id",
        thumbnailUrl = "",
        duration = duration,
        viewCount = 1_000L,
        uploadDate = "1 day ago",
        isLive = isLive,
        isUpcoming = isUpcoming,
        isScheduledLive = isScheduledLive,
        isCatalogOnly = isCatalogOnly,
        membersOnlyText = membersOnlyText,
    )

    private class FirstRandom : Random() {
        override fun nextBits(bitCount: Int): Int = 0
    }

    private class LastRandom : Random() {
        override fun nextBits(bitCount: Int): Int = if (bitCount == 0) 0 else (1 shl bitCount) - 1
    }

    @Test
    fun `picks only eligible playable saved videos`() {
        val normal = video("normal")
        val live = video("live", duration = 0, isLive = true)
        val catalog = video("catalog", isCatalogOnly = true)
        val upcoming = video("upcoming", isUpcoming = true)
        val scheduled = video("scheduled", isScheduledLive = true)
        val membersOnly = video("members", membersOnlyText = "Members only")
        val zeroLength = video("zero", duration = 0)
        val blankId = video(" ")
        val all = listOf(catalog, upcoming, scheduled, membersOnly, zeroLength, blankId, normal, live)

        assertThat(all.filter { it.canPickFromWatchLater() }.map { it.id }).containsExactly("normal", "live").inOrder()
        assertThat(pickWatchLaterVideo(all, random = FirstRandom())).isEqualTo(normal)
        assertThat(pickWatchLaterVideo(all, random = LastRandom())).isEqualTo(live)
        assertThat(pickWatchLaterVideo(listOf(catalog, upcoming, scheduled, membersOnly, zeroLength, blankId))).isNull()
        assertThat(pickWatchLaterVideo(emptyList())).isNull()
    }

    @Test
    fun `prefers unfinished and unwatched videos over watched ones when progress evidence exists`() {
        val unfinished = video("unfinished")
        val unwatched = video("unwatched")
        val watched = video("watched")
        val videos = listOf(unfinished, unwatched, watched)
        val isWatched: (Video) -> Boolean = { it.id == "watched" }

        assertThat(pickWatchLaterVideo(videos, isWatched, random = FirstRandom())).isEqualTo(unfinished)
        assertThat(pickWatchLaterVideo(videos, isWatched, random = LastRandom())).isEqualTo(unwatched)
        assertThat(pickWatchLaterVideo(videos, isWatched, random = FirstRandom())).isNotEqualTo(watched)

        // No progress evidence: every eligible card is in the same random pool.
        assertThat(
            pickWatchLaterVideo(listOf(unfinished, watched), isWatched = { false }, random = LastRandom()),
        ).isEqualTo(watched)

        // All watched: fall back to the eligible pool rather than returning nothing.
        assertThat(pickWatchLaterVideo(videos, isWatched = { true }, random = FirstRandom())).isEqualTo(unfinished)
        assertThat(
            pickWatchLaterVideo(listOf(unfinished, watched), isWatched = { true }, random = LastRandom()),
        ).isEqualTo(watched)
    }

    @Test
    fun `avoids immediate repeat when another candidate exists`() {
        val a = video("a")
        val b = video("b")
        val c = video("c")
        val videos = listOf(a, b, c)

        assertThat(pickWatchLaterVideo(videos, previousId = "a", random = FirstRandom())).isEqualTo(b)
        assertThat(pickWatchLaterVideo(videos, previousId = "a", random = LastRandom())).isEqualTo(c)
        assertThat(pickWatchLaterVideo(videos, previousId = "missing", random = FirstRandom())).isEqualTo(a)
        assertThat(pickWatchLaterVideo(listOf(a), previousId = "a", random = FirstRandom())).isEqualTo(a)

        // One unfinished previous pick plus one watched candidate: avoiding the repeat still wins.
        val watched = video("watched")
        assertThat(
            pickWatchLaterVideo(
                videos = listOf(a, watched),
                isWatched = { it.id == "watched" },
                previousId = "a",
                random = FirstRandom(),
            ),
        ).isEqualTo(watched)
    }

    @Test
    fun `duplicate saved ids are picked once and unavailable rows do not win`() {
        val first = video("dup", duration = 600)
        val duplicate = video("dup", duration = 900)
        val fallback = video("other")
        val picked =
            pickWatchLaterVideo(
                listOf(video("catalog", isCatalogOnly = true), first, duplicate, fallback),
                random = FirstRandom(),
            )

        assertThat(picked).isEqualTo(first)
        assertThat(
            pickWatchLaterVideo(
                listOf(video("catalog", isCatalogOnly = true), first, duplicate),
                random = FirstRandom(),
            ),
        ).isEqualTo(first)
    }
}
