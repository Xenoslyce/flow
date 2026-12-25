package io.github.aedev.flow.ui.components.library

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.dao.WatchProgress
import io.github.aedev.flow.data.model.Video
import org.junit.Test

class WatchLaterTimeBudgetTest {
    private fun video(
        id: String = "video",
        duration: Int = 1_800,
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

    private fun row(
        id: String = "video",
        position: Long,
        duration: Long = 1_800_000L,
        timestamp: Long = 1_000L,
    ) = WatchProgress(
        videoId = id,
        position = position,
        duration = duration,
        timestamp = timestamp,
    )

    @Test
    fun `uses remaining time for unfinished videos and full duration otherwise`() {
        val unfinished = video("unfinished", duration = 1_200)
        val unfinishedRow = row("unfinished", position = 900_000L, duration = 1_200_000L)
        val full = video("full", duration = 1_200)
        val noProgress = video("no-progress", duration = 300)
        val watched = video("watched", duration = 1_200)
        val watchedRow = row("watched", position = 1_150_000L, duration = 1_200_000L)

        assertThat(unfinished.watchLaterFitMs(unfinishedRow)).isEqualTo(300_000L)
        assertThat(unfinished.fitsWatchLaterTimeBudget(WatchLaterTimeBudget.FiveMinutes, unfinishedRow)).isTrue()
        assertThat(unfinished.fitsWatchLaterTimeBudget(WatchLaterTimeBudget.NoLimit, unfinishedRow)).isTrue()
        assertThat(full.fitsWatchLaterTimeBudget(WatchLaterTimeBudget.FifteenMinutes, null)).isFalse()
        assertThat(full.fitsWatchLaterTimeBudget(WatchLaterTimeBudget.ThirtyMinutes, null)).isTrue()
        assertThat(noProgress.fitsWatchLaterTimeBudget(WatchLaterTimeBudget.FiveMinutes, null)).isTrue()
        assertThat(watched.watchLaterFitMs(watchedRow)).isEqualTo(1_200_000L)
        assertThat(watched.fitsWatchLaterTimeBudget(WatchLaterTimeBudget.FifteenMinutes, watchedRow)).isFalse()
    }

    @Test
    fun `strict budgets drop unknown duration and unavailable videos while no-limit keeps everything`() {
        val unknown = video(duration = 0)
        val live = video("live", isLive = true)
        val upcoming = video("upcoming", isUpcoming = true)
        val scheduled = video("scheduled", isScheduledLive = true)
        val catalog = video("catalog", isCatalogOnly = true)
        val members = video("members", membersOnlyText = "Members only")
        val cases = listOf(video(), unknown, live, upcoming, scheduled, catalog, members)

        cases.forEach { candidate ->
            assertThat(candidate.fitsWatchLaterTimeBudget(WatchLaterTimeBudget.NoLimit, null)).isTrue()
        }
        listOf(unknown, live, upcoming, scheduled, catalog, members).forEach { candidate ->
            assertThat(candidate.fitsWatchLaterTimeBudget(WatchLaterTimeBudget.OneHour, null)).isFalse()
        }
    }
}
