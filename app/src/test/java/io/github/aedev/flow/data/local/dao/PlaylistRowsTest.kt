package io.github.aedev.flow.data.local.dao

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.entity.PlaylistVideoCrossRef
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** Removing one copy of a song a playlist holds twice leaves the other; adding counts only what was new. */
class PlaylistRowsTest {
    private val first = PlaylistVideoCrossRef("p", "x", position = 3L, addedAt = 1L)
    private val second = PlaylistVideoCrossRef("p", "x", position = 17L, addedAt = 1L)

    @Test
    fun `the second copy's row takes out only that copy`() =
        runTest {
            val dao = mockk<PlaylistDao>(relaxed = true)
            coEvery { dao.takePlaylistRows(any(), any()) } answers { callOriginal() }
            coEvery { dao.getCrossRefs("p", listOf("x")) } returns listOf(second, first)

            val taken = dao.takePlaylistRows("p", listOf("x" to 2))

            assertThat(taken).containsExactly(second)
            coVerify(exactly = 1) { dao.removeVideoAtPosition("p", 17L) }
            coVerify(exactly = 0) { dao.removeVideoAtPosition("p", 3L) }
        }

    @Test
    fun `a row with no copy number takes every copy`() =
        runTest {
            val dao = mockk<PlaylistDao>(relaxed = true)
            coEvery { dao.takePlaylistRows(any(), any()) } answers { callOriginal() }
            coEvery { dao.getCrossRefs("p", listOf("x")) } returns listOf(first, second)

            val taken = dao.takePlaylistRows("p", listOf("x" to null))

            assertThat(taken).containsExactly(first, second).inOrder()
        }

    @Test
    fun `adding counts only the songs the playlist did not hold`() =
        runTest {
            val dao = mockk<PlaylistDao>(relaxed = true)
            coEvery { dao.appendPlaylistVideos(any(), any(), any()) } answers { callOriginal() }
            coEvery { dao.getVideoIdsInPlaylist("p") } returns listOf("a", "b")
            coEvery { dao.getMaxPlaylistPosition("p") } returns 1L

            val added = dao.appendPlaylistVideos("p", listOf("a", "c", "c", "d"), fallbackThumbnail = "")

            assertThat(added).isEqualTo(2)
        }
}
