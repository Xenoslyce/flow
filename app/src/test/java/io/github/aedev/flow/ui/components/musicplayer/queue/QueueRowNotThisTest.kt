package io.github.aedev.flow.ui.components.musicplayer.queue

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class QueueRowNotThisTest {
    @Test
    fun `a radio suggestion can be turned down after joining the queue`() {
        assertThat(withNotThis(queueRowMenuActions(isRadioItem = true, index = -1, lastIndex = 5)))
            .containsExactly(QueueRowMenuAction.PLAY_NEXT, QueueRowMenuAction.ADD_TO_QUEUE, QueueRowMenuAction.NOT_THIS)
            .inOrder()
    }

    @Test
    fun `a queued radio pick offers Not this just before Remove`() {
        assertThat(withNotThis(queueRowMenuActions(isRadioItem = false, index = 3, lastIndex = 3)))
            .containsExactly(
                QueueRowMenuAction.PLAY_NEXT,
                QueueRowMenuAction.MOVE_UP,
                QueueRowMenuAction.NOT_THIS,
                QueueRowMenuAction.REMOVE,
                QueueRowMenuAction.SELECT,
            ).inOrder()
    }

    @Test
    fun `Not this is never offered twice`() {
        val once = withNotThis(queueRowMenuActions(isRadioItem = true, index = -1, lastIndex = 0))
        assertThat(withNotThis(once)).isEqualTo(once)
    }
}
