package io.github.aedev.flow.ui.components.library

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.dao.WatchProgress
import io.github.aedev.flow.data.model.Video
import org.junit.Test

class WatchLaterResumeTest {
    private fun video(
        id: String,
        duration: Int = 600,
        isLive: Boolean = false,
        isShort: Boolean = false,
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
        isShort = isShort,
        isUpcoming = isUpcoming,
        isScheduledLive = isScheduledLive,
        isCatalogOnly = isCatalogOnly,
        membersOnlyText = membersOnlyText,
    )

    private fun row(
        id: String,
        position: Long,
        duration: Long = 600_000L,
        timestamp: Long = 1_000L,
        isMusic: Boolean = false,
        isLocal: Boolean = false,
        isShort: Boolean = false,
    ) = WatchProgress(
        videoId = id,
        position = position,
        duration = duration,
        timestamp = timestamp,
        isMusic = isMusic,
        isLocal = isLocal,
        isShort = isShort,
    )

    @Test
    fun `picks the most recently watched unfinished saved video with progress and remaining time`() {
        val older = video("older")
        val recent = video("recent")
        val watched = video("watched")
        val rows =
            mapOf(
                older.id to row(older.id, position = 120_000L, duration = 600_000L, timestamp = 100L),
                recent.id to row(recent.id, position = 180_000L, duration = 600_000L, timestamp = 300L),
                watched.id to row(watched.id, position = 590_000L, duration = 600_000L, timestamp = 400L),
            )

        val picked = pickWatchLaterResume(listOf(older, recent, watched), rows)

        assertThat(picked?.video).isEqualTo(recent)
        assertThat(picked?.progress).isWithin(0.0001f).of(0.3f)
        assertThat(picked?.remainingMs).isEqualTo(420_000L)
        assertThat(pickWatchLaterResume(emptyList(), rows)).isNull()
        assertThat(pickWatchLaterResume(listOf(older, recent, watched), emptyMap())).isNull()
    }

    @Test
    fun `ignores barely started watched unknown-length and non-video history rows`() {
        val barelyStarted = video("barely")
        val unknownLength = video("unknown", duration = 0)
        val shortTail = video("tail")
        val live = video("live", isLive = true)
        val short = video("short", isShort = true)
        val rows =
            mapOf(
                barelyStarted.id to row(barelyStarted.id, position = 5_000L, duration = 600_000L),
                unknownLength.id to row(unknownLength.id, position = 180_000L, duration = 600_000L),
                "missing-duration" to row("missing-duration", position = 180_000L, duration = 0L),
                shortTail.id to row(shortTail.id, position = 200_000L, duration = 225_000L),
                live.id to row(live.id, position = 180_000L, duration = 600_000L),
                short.id to row(short.id, position = 180_000L, duration = 600_000L),
                "music" to row("music", position = 180_000L, duration = 600_000L, isMusic = true),
                "local" to row("local", position = 180_000L, duration = 600_000L, isLocal = true),
                "short-row" to row("short-row", position = 180_000L, duration = 600_000L, isShort = true),
                "mismatch" to row("other", position = 180_000L, duration = 600_000L),
            )
        val videos =
            listOf(
                barelyStarted,
                unknownLength,
                video("missing-duration"),
                shortTail,
                live,
                short,
                video("music"),
                video("local"),
                video("short-row"),
                video("mismatch"),
            )

        assertThat(pickWatchLaterResume(videos, rows)).isNull()
        rows.filterKeys { it != "mismatch" }.values.forEach { progress ->
            val matching = videos.first { it.id == progress.videoId }
            assertThat(watchLaterResumeFor(matching, progress)).isNull()
        }
        assertThat(watchLaterResumeFor(video("mismatch"), rows.getValue("mismatch"))).isNull()
    }

    @Test
    fun `ignores unavailable saved videos even when progress exists`() {
        val unfinishedRow = { id: String -> row(id, position = 180_000L, duration = 600_000L) }
        val cases =
            listOf(
                video("catalog", isCatalogOnly = true),
                video("upcoming", isUpcoming = true),
                video("scheduled", isScheduledLive = true),
                video("members", membersOnlyText = "Members only"),
                video("blank").copy(id = " "),
            )

        cases.forEach { video ->
            assertThat(watchLaterResumeFor(video, unfinishedRow(video.id))).isNull()
        }
    }

    @Test
    fun `keeps the first saved video when watch timestamps tie and deduplicates ids`() {
        val first = video("first")
        val duplicate = video("first", duration = 900)
        val second = video("second")
        val rows =
            mapOf(
                first.id to row(first.id, position = 180_000L, duration = 600_000L, timestamp = 500L),
                second.id to row(second.id, position = 180_000L, duration = 600_000L, timestamp = 500L),
            )

        val picked = pickWatchLaterResume(listOf(first, duplicate, second), rows)

        assertThat(picked?.video).isEqualTo(first)
    }
}
