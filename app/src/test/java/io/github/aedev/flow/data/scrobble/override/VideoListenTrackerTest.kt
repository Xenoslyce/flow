package io.github.aedev.flow.data.scrobble.override

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class VideoListenTrackerTest {
    private var now = 0L
    private val tracker = VideoListenTracker { now }

    @Test
    fun `counts only time spent playing`() {
        tracker.onItem("v", nowMs = 1_000)
        tracker.onPlaying(true)
        now += 30_000
        tracker.onPlaying(false)
        now += 60_000
        tracker.onPlaying(true)
        now += 10_000

        assertThat(tracker.playedMs()).isEqualTo(40_000)
        assertThat(tracker.startedAtMs).isEqualTo(1_000)
    }

    @Test
    fun `remaining time is null while paused and after the scrobble`() {
        tracker.onItem("v", 0)
        assertThat(tracker.remainingMs(100_000)).isNull()
        tracker.onPlaying(true)
        now += 40_000
        assertThat(tracker.remainingMs(100_000)).isEqualTo(60_000)
        now += 70_000
        assertThat(tracker.remainingMs(100_000)).isEqualTo(0)
        assertThat(tracker.markScrobbled()).isTrue()
        assertThat(tracker.markScrobbled()).isFalse()
        assertThat(tracker.remainingMs(100_000)).isNull()
    }

    @Test
    fun `a new item starts a new listen and the same item keeps it`() {
        tracker.onItem("a", 0)
        tracker.onPlaying(true)
        now += 5_000
        assertThat(tracker.markAnnounced()).isTrue()
        assertThat(tracker.onItem("a", 99)).isFalse()
        assertThat(tracker.playedMs()).isEqualTo(5_000)
        assertThat(tracker.markAnnounced()).isFalse()

        assertThat(tracker.onItem("b", 7_000)).isTrue()
        assertThat(tracker.playedMs()).isEqualTo(0)
        assertThat(tracker.markAnnounced()).isTrue()
        assertThat(tracker.startedAtMs).isEqualTo(7_000)
    }

    @Test
    fun `no item counts nothing`() {
        tracker.onItem(null, 0)
        tracker.onPlaying(true)
        now += 10_000
        assertThat(tracker.playedMs()).isEqualTo(0)
        assertThat(tracker.markAnnounced()).isFalse()
        assertThat(tracker.markScrobbled()).isFalse()
    }
}
