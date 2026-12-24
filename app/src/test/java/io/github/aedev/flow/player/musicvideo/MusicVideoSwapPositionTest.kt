package io.github.aedev.flow.player.musicvideo

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MusicVideoSwapPositionTest {
    @Test
    fun `a place inside the other version carries over`() {
        assertThat(MusicVideoPlanner.swapPosition(90_000, durationSeconds = 310)).isEqualTo(90_000)
        assertThat(MusicVideoPlanner.swapPosition(300_000, durationSeconds = 0)).isEqualTo(300_000)
    }

    @Test
    fun `a place past the other version's end starts it from the top`() {
        assertThat(MusicVideoPlanner.swapPosition(300_000, durationSeconds = 201)).isEqualTo(0)
        assertThat(MusicVideoPlanner.swapPosition(200_500, durationSeconds = 201)).isEqualTo(0)
    }

    @Test
    fun `a negative place starts from the top`() {
        assertThat(MusicVideoPlanner.swapPosition(-5, durationSeconds = 201)).isEqualTo(0)
    }
}
