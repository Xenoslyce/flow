package io.github.aedev.flow.player

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AbLoopStepsTest {
    @Test
    fun `three taps set A, then B, then stop`() {
        val a = AbLoopSteps.next(null, "song", 10_000)
        val b = AbLoopSteps.next(a, "song", 25_000)

        assertThat(a).isEqualTo(AbLoop("song", 10_000))
        assertThat(b).isEqualTo(AbLoop("song", 10_000, 25_000))
        assertThat(AbLoopSteps.next(b, "song", 12_000)).isNull()
    }

    @Test
    fun `B before A swaps the marks`() {
        val a = AbLoop("song", 30_000)

        assertThat(AbLoopSteps.next(a, "song", 20_000)).isEqualTo(AbLoop("song", 20_000, 30_000))
    }

    @Test
    fun `a second tap within a second keeps waiting for B`() {
        val a = AbLoop("song", 30_000)

        assertThat(AbLoopSteps.next(a, "song", 30_400)).isEqualTo(a)
    }

    @Test
    fun `a loop left on another song starts over on this one`() {
        val old = AbLoop("other", 1_000, 5_000)

        assertThat(AbLoopSteps.next(old, "song", 7_000)).isEqualTo(AbLoop("song", 7_000))
    }
}
