package io.github.aedev.flow.data.local.dao

import com.google.common.truth.Truth.assertThat
import org.junit.Test

// ULTRA-037: plans are occurrence-aware — the k-th stored copy moves to the k-th wanted copy,
// removals name positions, and repeated wanted ids insert per occurrence.
class PlaylistSyncPlanTest {
    private fun rows(vararg ids: String) = ids.mapIndexed { index, id -> PlaylistVideoPosition(id, index.toLong()) }

    private fun at(
        id: String,
        position: Long,
    ) = PlaylistVideoPosition(id, position)

    private fun move(
        id: String,
        from: Long,
        to: Long,
    ) = PlaylistMove(id, from, to)

    @Test
    fun `an unchanged playlist plans no writes`() {
        val plan = planPlaylistSync(rows("a", "b", "c"), listOf("a", "b", "c"))

        assertThat(plan.isEmpty).isTrue()
    }

    @Test
    fun `an empty playlist inserts every wanted video in order`() {
        val plan = planPlaylistSync(emptyList(), listOf("a", "b"))

        assertThat(plan.insert).containsExactly(at("a", 0), at("b", 1)).inOrder()
        assertThat(plan.removePositions).isEmpty()
        assertThat(plan.move).isEmpty()
    }

    @Test
    fun `videos the creator removed are removed and the rest move up`() {
        val plan = planPlaylistSync(rows("a", "gone", "b"), listOf("a", "b"))

        assertThat(plan.removePositions).containsExactly(1L)
        assertThat(plan.move).containsExactly(move("b", 2, 1))
        assertThat(plan.insert).isEmpty()
    }

    @Test
    fun `a new video is inserted and only the rows after it move`() {
        val plan = planPlaylistSync(rows("a", "b", "c"), listOf("a", "new", "b", "c"))

        assertThat(plan.insert).containsExactly(at("new", 1))
        assertThat(plan.move).containsExactly(move("b", 1, 2), move("c", 2, 3)).inOrder()
        assertThat(plan.removePositions).isEmpty()
    }

    @Test
    fun `a second sync keeps every stored row, so dates added stay`() {
        val first = planPlaylistSync(emptyList(), listOf("a", "b", "c"))
        val stored = first.insert

        val second = planPlaylistSync(stored, listOf("c", "a", "b", "d"))

        assertThat(second.insert.map { it.videoId }).containsExactly("d")
        assertThat(second.removePositions).isEmpty()
        assertThat(second.move).containsExactly(move("c", 2, 0), move("a", 0, 1), move("b", 1, 2)).inOrder()
    }

    @Test
    fun `legacy positions are renumbered once, then a later sync writes nothing`() {
        val legacy = listOf(at("a", -300), at("b", -200), at("c", 7))

        val plan = planPlaylistSync(legacy, listOf("a", "b", "c"))

        assertThat(plan.move).containsExactly(move("a", -300, 0), move("b", -200, 1), move("c", 7, 2)).inOrder()
        assertThat(plan.insert).isEmpty()
        val stored = plan.move.map { PlaylistVideoPosition(it.videoId, it.toPosition) }
        assertThat(planPlaylistSync(stored, listOf("a", "b", "c")).isEmpty).isTrue()
    }

    @Test
    fun `a repeated wanted id inserts per occurrence`() {
        val plan = planPlaylistSync(emptyList(), listOf("a", "b", "a"))

        assertThat(plan.insert).containsExactly(at("a", 0), at("b", 1), at("a", 2)).inOrder()
    }

    @Test
    fun `occurrences match in order and extra stored copies are removed by position`() {
        val plan = planPlaylistSync(rows("a", "b", "a"), listOf("a", "a"))

        assertThat(plan.removePositions).containsExactly(1L)
        assertThat(plan.move).containsExactly(move("a", 2, 1))
        assertThat(plan.insert).isEmpty()
    }
}
