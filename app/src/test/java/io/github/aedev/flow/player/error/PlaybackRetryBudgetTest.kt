package io.github.aedev.flow.player.error

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Jan 2, Milestone 2 B4: a video gets three blind reloads, then stops and says why; the next video starts fresh. */
class PlaybackRetryBudgetTest {
    @Test
    fun `three reloads, then none until the next video`() {
        val budget = PlaybackRetryBudget()
        assertThat(List(4) { budget.spend() }).containsExactly(true, true, true, false).inOrder()
        budget.reset()
        assertThat(budget.spend()).isTrue()
    }
}
