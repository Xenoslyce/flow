package io.github.aedev.flow.player

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AbLoopTimingTest {
    @Test
    fun `a loop with room to line a tail up plays seamlessly, a short one seeks back at B`() {
        assertThat(AbLoopTiming.seamless(startMs = 10_000, endMs = 12_000, speed = 1f, restartMs = 250)).isTrue()
        assertThat(AbLoopTiming.seamless(startMs = 10_000, endMs = 11_500, speed = 1f, restartMs = 250)).isFalse()
        // At double speed a two-second loop goes by in one.
        assertThat(AbLoopTiming.seamless(startMs = 10_000, endMs = 12_000, speed = 2f, restartMs = 250)).isFalse()
    }

    @Test
    fun `the tail takes over one restart before B and lines up before that`() {
        assertThat(AbLoopTiming.handOffMs(endMs = 20_000, restartMs = 300, speed = 1f)).isEqualTo(19_700)
        assertThat(AbLoopTiming.lineUpMs(endMs = 20_000, restartMs = 300, speed = 1f)).isEqualTo(18_500)
        // Positions are in the song, so a faster song covers more of it in the same time.
        assertThat(AbLoopTiming.handOffMs(endMs = 20_000, restartMs = 300, speed = 2f)).isEqualTo(19_400)
    }

    @Test
    fun `the tail waits ahead of the line-up point by its head start`() {
        assertThat(AbLoopTiming.tailWaitsAtMs(lineUpMs = 18_500, headStartMs = 250, speed = 1f)).isEqualTo(18_900)
    }

    @Test
    fun `a hand-off on time seeks to A, a late one comes back past A by as much`() {
        assertThat(AbLoopTiming.seekTargetMs(startMs = 10_000, endMs = 20_000, sessionMs = 19_700, restartMs = 300, speed = 1f))
            .isEqualTo(10_000)
        assertThat(AbLoopTiming.seekTargetMs(startMs = 10_000, endMs = 20_000, sessionMs = 19_740, restartMs = 300, speed = 1f))
            .isEqualTo(10_040)
        assertThat(AbLoopTiming.seekTargetMs(startMs = 10_000, endMs = 20_000, sessionMs = 19_600, restartMs = 300, speed = 1f))
            .isEqualTo(10_000)
    }

    @Test
    fun `the restart is measured from where the song was first seen moving`() {
        // Seen 400 ms after the seek, already 60 ms past A: it was heard 340 ms after the seek.
        assertThat(
            AbLoopTiming.measuredRestartMs(seekAtMs = 1_000, seenAtMs = 1_400, seenPositionMs = 10_060, targetMs = 10_000, speed = 1f),
        ).isEqualTo(340)
    }

    @Test
    fun `each pass moves halfway to the restart it measured, within bounds`() {
        assertThat(AbLoopTiming.learnedRestartMs(previousMs = 250, measuredMs = 350)).isEqualTo(300)
        assertThat(AbLoopTiming.learnedRestartMs(previousMs = 900, measuredMs = 5_000)).isEqualTo(1_000)
        assertThat(AbLoopTiming.learnedRestartMs(previousMs = 20, measuredMs = 0)).isEqualTo(20)
    }
}
