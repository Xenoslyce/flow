package io.github.aedev.flow.player.radio

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * Occurrence-aware waiting (ULTRA-024): the radio owns at most as many queued copies of a
 * song as it appended; a manual duplicate beyond that count stays the listener's.
 */
class RadioLeaningOccurrenceTest {
    @Test
    fun `only the appended count of duplicates counts as waiting`() {
        val queue = listOf("cur", "x", "x", "y", "x")

        val waiting = RadioLeaning.waiting(queue, radioIds = listOf("x"), after = 0)

        assertThat(waiting).containsExactly(1).inOrder()
    }

    @Test
    fun `two appended copies wait twice`() {
        val queue = listOf("cur", "x", "x", "y", "x")

        val waiting = RadioLeaning.waiting(queue, radioIds = listOf("x", "x"), after = 0)

        assertThat(waiting).containsExactly(1, 2).inOrder()
    }

    @Test
    fun `occurrences at or before the anchor never wait`() {
        val queue = listOf("x", "cur", "x")

        val waiting = RadioLeaning.waiting(queue, radioIds = listOf("x"), after = 1)

        assertThat(waiting).containsExactly(2).inOrder()
    }
}
