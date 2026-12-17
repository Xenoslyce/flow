package io.github.aedev.flow.data.local.dao

import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Test

// ULTRA-037: changedPositions returns occurrence moves (from -> to); the dao writes them in two
// phases through scratch positions (Long.MIN_VALUE + from) so finals never collide mid-flight.
class PlaylistReorderPlanTest {
    private val stored = rows("a", "b", "c", "d", "e")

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
    fun `moving down writes only the range it crossed`() {
        assertThat(changedPositions(stored, listOf("a", "c", "d", "b", "e")))
            .containsExactly(move("c", 2, 1), move("d", 3, 2), move("b", 1, 3))
            .inOrder()
    }

    @Test
    fun `moving up writes only the range it crossed`() {
        assertThat(changedPositions(stored, listOf("a", "d", "b", "c", "e")))
            .containsExactly(move("d", 3, 1), move("b", 1, 2), move("c", 2, 3))
            .inOrder()
    }

    @Test
    fun `moving to the top writes the rows above it`() {
        assertThat(changedPositions(stored, listOf("d", "a", "b", "c", "e")))
            .containsExactly(move("d", 3, 0), move("a", 0, 1), move("b", 1, 2), move("c", 2, 3))
            .inOrder()
    }

    @Test
    fun `moving to the bottom writes the rows below it`() {
        assertThat(changedPositions(stored, listOf("a", "c", "d", "e", "b")))
            .containsExactly(move("c", 2, 1), move("d", 3, 2), move("e", 4, 3), move("b", 1, 4))
            .inOrder()
    }

    @Test
    fun `an unchanged order writes nothing`() {
        assertThat(changedPositions(stored, listOf("a", "b", "c", "d", "e"))).isEmpty()
    }

    @Test
    fun `gapped or negative positions get every row renumbered`() {
        val legacy = listOf(at("a", -30), at("b", -20), at("c", 4))

        assertThat(changedPositions(legacy, listOf("b", "a", "c")))
            .containsExactly(move("b", -20, 0), move("a", -30, 1), move("c", 4, 2))
            .inOrder()
    }

    @Test
    fun `an order that does not match the stored videos moves matched occurrences only`() {
        assertThat(changedPositions(rows("a", "b", "c"), listOf("b", "a")))
            .containsExactly(move("b", 1, 0), move("a", 0, 1))
            .inOrder()
    }

    @Test
    fun `duplicate occurrences move by position, not by video`() {
        assertThat(changedPositions(rows("a", "b", "a"), listOf("a", "a", "b")))
            .containsExactly(move("a", 2, 1), move("b", 1, 2))
            .inOrder()
    }

    @Test
    fun `the dao writes only moved rows and keeps the thumbnail when the first video stays`() =
        runTest {
            val dao = daoWith(rows("a", "b", "c"))

            dao.reorderPlaylistVideos("p", listOf("a", "c", "b"))

            coVerify(exactly = 1) { dao.updatePlaylistVideoPositionAt("p", 2L, Long.MIN_VALUE + 2L) }
            coVerify(exactly = 1) { dao.updatePlaylistVideoPositionAt("p", 1L, Long.MIN_VALUE + 1L) }
            coVerify(exactly = 1) { dao.updatePlaylistVideoPositionAt("p", Long.MIN_VALUE + 2L, 1L) }
            coVerify(exactly = 1) { dao.updatePlaylistVideoPositionAt("p", Long.MIN_VALUE + 1L, 2L) }
            coVerify(exactly = 0) { dao.updatePlaylistVideoPositionAt("p", 0L, any()) }
            coVerify(exactly = 0) { dao.updatePlaylistThumbnail(any(), any()) }
        }

    @Test
    fun `the dao updates the thumbnail when the first video changes`() =
        runTest {
            val dao = daoWith(rows("a", "b", "c"))
            coEvery { dao.getFirstVideoThumbnail("p") } returns "b-thumb"

            dao.reorderPlaylistVideos("p", listOf("b", "a", "c"))

            coVerify(exactly = 1) { dao.updatePlaylistThumbnail("p", "b-thumb") }
        }

    private fun daoWith(current: List<PlaylistVideoPosition>) =
        mockk<PlaylistDao>(relaxed = true).also {
            coEvery { it.reorderPlaylistVideos(any(), any()) } answers { callOriginal() }
            coEvery { it.getPlaylistVideoPositions("p") } returns current
        }
}
