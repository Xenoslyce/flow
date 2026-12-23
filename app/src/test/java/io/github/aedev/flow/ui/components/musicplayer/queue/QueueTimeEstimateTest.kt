package io.github.aedev.flow.ui.components.musicplayer.queue

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import org.junit.Test

class QueueTimeEstimateTest {
    private fun track(
        id: String,
        duration: Int,
    ) = MusicTrack(
        videoId = id,
        title = id,
        artist = "",
        thumbnailUrl = "",
        duration = duration,
    )

    @Test
    fun `tail counts only queued tracks after the current one`() {
        val queue =
            listOf(
                track("before", 300),
                track("current", 200),
                track("next", 180),
                track("after", 90),
            )

        val base = queueTimeBase(queue, currentIndex = 1)

        assertThat(base.hasCurrentTrack).isTrue()
        assertThat(base.tailKnownSeconds).isEqualTo(270L)
        assertThat(base.tailUnknownTracks).isEqualTo(0)
    }

    @Test
    fun `duplicate video ids count once per occurrence`() {
        val queue =
            listOf(
                track("same", 120),
                track("same", 120),
                track("same", 180),
            )

        val base = queueTimeBase(queue, currentIndex = 0)

        assertThat(base.tailKnownSeconds).isEqualTo(300L)
        assertThat(base.estimate(currentDurationMs = 120_000L, currentPositionMs = 0L).knownMillis)
            .isEqualTo(420_000L)
    }

    @Test
    fun `unknown durations are counted separately and never treated as zero`() {
        val queue =
            listOf(
                track("current", 200),
                track("zero", 0),
                track("negative", -5),
                track("known", 60),
            )

        val base = queueTimeBase(queue, currentIndex = 0)
        val estimate = base.estimate(currentDurationMs = 0L, currentPositionMs = 0L)

        assertThat(base.tailKnownSeconds).isEqualTo(60L)
        assertThat(base.tailUnknownTracks).isEqualTo(2)
        assertThat(estimate.unknownTracks).isEqualTo(3)
        assertThat(estimate.hasKnownDuration).isTrue()
        assertThat(estimate.knownMillis).isEqualTo(60_000L)
        assertThat(estimate.display()).isEqualTo(QueueTimeDisplay(knownMinutes = 1L, unknownTracks = 3))
    }

    @Test
    fun `remaining current time subtracts position and clamps stale ticks`() {
        val base = queueTimeBase(listOf(track("current", 200), track("next", 60)), currentIndex = 0)

        assertThat(base.estimate(currentDurationMs = 200_000L, currentPositionMs = 45_500L).knownMillis)
            .isEqualTo(214_500L)
        assertThat(base.estimate(currentDurationMs = 200_000L, currentPositionMs = 250_000L).knownMillis)
            .isEqualTo(60_000L)
        assertThat(base.estimate(currentDurationMs = 200_000L, currentPositionMs = -10_000L).knownMillis)
            .isEqualTo(260_000L)
    }

    @Test
    fun `all unknown lengths produce no invented minutes`() {
        val base = queueTimeBase(listOf(track("current", 0), track("next", 0)), currentIndex = 0)
        val display = base.estimate(currentDurationMs = 0L, currentPositionMs = 0L).display()

        assertThat(display).isEqualTo(QueueTimeDisplay(knownMinutes = null, unknownTracks = 2))
        assertThat(display.isEmpty).isFalse()
    }

    @Test
    fun `empty queue and a queue with no current track have honest estimates`() {
        val empty = queueTimeBase(emptyList(), currentIndex = 0)
        assertThat(empty.hasCurrentTrack).isFalse()
        assertThat(empty.estimate(currentDurationMs = 0L, currentPositionMs = 0L).display().isEmpty).isTrue()

        val allUpcoming = queueTimeBase(listOf(track("a", 100), track("b", 60)), currentIndex = -1)
        assertThat(allUpcoming.hasCurrentTrack).isFalse()
        val estimate = allUpcoming.estimate(currentDurationMs = 0L, currentPositionMs = 0L)
        assertThat(estimate.knownMillis).isEqualTo(160_000L)
        assertThat(estimate.unknownTracks).isEqualTo(0)
        assertThat(estimate.hasKnownDuration).isTrue()
    }

    @Test
    fun `minutes floor into display buckets so position ticks mostly keep the same label`() {
        val base = queueTimeBase(listOf(track("current", 305), track("next", 120)), currentIndex = 0)

        val atStart = base.estimate(currentDurationMs = 305_000L, currentPositionMs = 0L).display()
        val oneSecondLater = base.estimate(currentDurationMs = 305_000L, currentPositionMs = 1_000L).display()
        val oneMinuteLater = base.estimate(currentDurationMs = 305_000L, currentPositionMs = 60_000L).display()

        assertThat(atStart.knownMinutes).isEqualTo(7L)
        assertThat(oneSecondLater).isEqualTo(atStart)
        assertThat(oneMinuteLater.knownMinutes).isEqualTo(6L)
    }

    @Test
    fun `under a minute stays a visible bucket instead of disappearing`() {
        val base = queueTimeBase(listOf(track("current", 30)), currentIndex = 0)

        val display = base.estimate(currentDurationMs = 30_000L, currentPositionMs = 0L).display()

        assertThat(display).isEqualTo(QueueTimeDisplay(knownMinutes = 0L, unknownTracks = 0))
        assertThat(base.estimate(currentDurationMs = 30_000L, currentPositionMs = 30_000L).display())
            .isEqualTo(QueueTimeDisplay(knownMinutes = 0L, unknownTracks = 0))
    }
}
